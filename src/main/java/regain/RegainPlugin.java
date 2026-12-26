package regain;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapView;
import org.bukkit.plugin.java.JavaPlugin;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

public final class RegainPlugin extends JavaPlugin {

    private static final long DAY = 24 * 3600 * 1000L;
    /** The dragon's island: pillars, fountain and gateways belong together. */
    private static final int END_ISLAND = 12;

    /** Null while config.yml has a mistake in it. */
    private volatile Settings settings;
    private volatile String mistake;
    private volatile Thread scan;
    private volatile boolean stopping;
    private final AtomicBoolean busy = new AtomicBoolean();

    /** Plugins are loaded before the worlds: nothing else holds the files yet. */
    @Override
    public void onLoad() {
        read();
        // a plugin manager can load a plugin at any time, and then the server is writing in these files
        if (!Bukkit.getWorlds().isEmpty()) return;
        try {
            for (Ledger ledger : ledgers()) if (ledger.todo() != Ledger.Todo.NOTHING) work(ledger);
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Cannot read what is left to do", e);
        }
    }

    private void work(Ledger ledger) {
        String world = ledger.text("world");
        if (settings == null) {
            getLogger().severe("config.yml: " + mistake + ". Nothing was changed in " + world + ", the work waits for the next restart.");
            return;
        }
        try {
            long start = System.nanoTime();
            Path players = ledger.text("players").isEmpty() ? null : Path.of(ledger.text("players"));
            List<Box> places = Players.places(players, world, getLogger());
            Removal removal = new Removal(ledger.removed(), getLogger());
            if (ledger.todo() == Ledger.Todo.REMOVE) {
                removal.remove(Survey.load(ledger.scan()), places);
                long[] size = removal.size();
                ledger.write("todo", Ledger.Todo.NOTHING, "chunks", size[0], "bytes", size[1]);
                getLogger().info(world + ": " + size[0] + " chunks set aside (" + bytes(size[1]) + "), they will grow back. "
                        + removal.kept + " had changed since the scan and stay. " + (System.nanoTime() - start) / 1_000_000 + " ms");
            } else {
                removal.undo(Path.of(ledger.text("folder")), ledger.text("dimension"), new Traces(settings.naturalBlocks()), settings.livedMinutes(), places);
                delete(ledger.removed());
                ledger.write("todo", Ledger.Todo.NOTHING, "chunks", 0, "bytes", 0);
                getLogger().info(world + ": the land is back as it was, except " + removal.kept + " chunks where somebody has built or stayed since. "
                        + (System.nanoTime() - start) / 1_000_000 + " ms");
            }
            if (removal.skipped > 0) getLogger().warning(removal.skipped + " region files could not be read and were left alone.");
        } catch (IOException | RuntimeException e) {
            getLogger().log(Level.SEVERE, "Stopped halfway in " + world + ". Every chunk is either in the world or in "
                    + ledger.removed() + ", and the work goes on at the next restart. /regain cancel to give up.", e);
        }
    }

    @Override
    public void onEnable() {
        if (mistake != null) getLogger().severe("config.yml: " + mistake);
        Messages.load(this);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, e -> e.registrar().register(command(), "Lets unused land grow back"));
    }

    @Override
    public void onDisable() {
        stopping = true;
        Thread running = scan;
        if (running != null)
            try {
                running.join(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        Messages.close();
    }

    private void read() {
        saveDefaultConfig();
        try (var in = new InputStreamReader(getResource("config.yml"), StandardCharsets.UTF_8)) {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.load(getDataPath().resolve("config.yml").toFile());
            yaml.setDefaults(YamlConfiguration.loadConfiguration(in));
            settings = Settings.read(yaml);
            mistake = null;
        } catch (IOException | InvalidConfigurationException e) {
            settings = null;
            mistake = e.getMessage();
        }
    }

    private LiteralCommandNode<CommandSourceStack> command() {
        return Commands.literal("regain").requires(s -> s.getSender().hasPermission("regain.admin")).executes(c -> {
                    for (World w : Bukkit.getWorlds()) status(c.getSource().getSender(), w);
                    if (busy.get()) c.getSource().getSender().sendMessage(Messages.of("busy"));
                    return Command.SINGLE_SUCCESS;
                })
                .then(on("scan", this::scan)).then(on("map", this::map)).then(on("apply", this::apply))
                .then(on("cancel", this::cancel)).then(on("undo", this::undo)).then(on("drop", this::drop))
                .then(Commands.literal("why").executes(c -> why(c.getSource())))
                .then(Commands.literal("reload").executes(c -> {
                    read();
                    Messages.load(this);
                    c.getSource().getSender().sendMessage(settings == null ? mistake() : Messages.of("reloaded"));
                    return settings == null ? 0 : Command.SINGLE_SUCCESS;
                })).build();
    }

    private interface Action {
        void run(Audience to, World world, Ledger ledger) throws IOException;
    }

    /** A subcommand for the world given, or else the one the sender is in. */
    private LiteralArgumentBuilder<CommandSourceStack> on(String name, Action action) {
        return Commands.literal(name).executes(c -> run(reader(c.getSource(), name), c.getSource().getLocation().getWorld(), action))
                .then(Commands.argument("world", ArgumentTypes.world()).executes(c -> run(reader(c.getSource(), name), c.getArgument("world", World.class), action)));
    }

    /** The console can hand the map to somebody: execute as Lina run regain map. */
    private static Audience reader(CommandSourceStack source, String name) {
        return name.equals("map") && source.getExecutor() instanceof Player p ? p : source.getSender();
    }

    private int run(Audience to, World world, Action action) {
        try {
            action.run(to, world, ledger(world));
            return Command.SINGLE_SUCCESS;
        } catch (IOException | RuntimeException e) {
            failed(to, e);
            return 0;
        }
    }

    private void failed(Audience to, Exception e) {
        getLogger().log(Level.SEVERE, "/regain", e);
        to.sendMessage(Messages.of("failed", Messages.arg("error", e.getMessage())));
    }

    private void scan(Audience to, World world, Ledger ledger) {
        Settings now = settings;
        if (now == null) {
            to.sendMessage(mistake());
            return;
        }
        for (String name : now.keep().keySet())
            if (Bukkit.getWorlds().stream().noneMatch(w -> named(w, name))) {
                to.sendMessage(Component.text("config.yml: keep: no world called \"" + name + "\"", NamedTextColor.RED));
                return;
            }
        if (ledger.todo() != Ledger.Todo.NOTHING) {
            to.sendMessage(Messages.of("waiting", world(world)));
            return;
        }
        if (!busy.compareAndSet(false, true)) {
            to.sendMessage(Messages.of("busy"));
            return;
        }
        try {
            List<Box> claims = Claims.in(world), areas = new ArrayList<>();
            now.keep().forEach((name, boxes) -> {
                if (named(world, name)) areas.addAll(boxes);
            });
            Location spawn = world.getSpawnLocation();
            areas.add(Box.around(spawn.getBlockX(), spawn.getBlockZ(), now.aroundSpawn()));
            String dimension = switch (world.getEnvironment()) {
                case NETHER -> "the_nether";
                case THE_END -> "the_end";
                default -> "overworld";
            };
            if (dimension.equals("the_end")) areas.add(Box.around(0, 0, END_ISLAND));
            Path folder = world.getWorldPath().toAbsolutePath().normalize(), players = Players.folder(folder);
            Survey survey = new Survey(folder, world.getKey().asString(), dimension, System.currentTimeMillis());
            to.sendMessage(Messages.of("scanning", world(world)));
            List<String> unknown = Claims.unknown();
            if (!unknown.isEmpty()) to.sendMessage(Messages.of("unknown-claims", Messages.arg("plugins", String.join(", ", unknown))));
            Thread thread = new Thread(() -> scan(to, survey, ledger, now, claims, areas, players), "Regain scan");
            thread.setPriority(Thread.MIN_PRIORITY);
            thread.setDaemon(true);
            scan = thread;
            thread.start();
        } catch (RuntimeException | Error e) {
            busy.set(false);
            throw e;
        }
    }

    private void scan(Audience to, Survey survey, Ledger ledger, Settings now, List<Box> claims, List<Box> areas, Path players) {
        try {
            areas.addAll(Players.places(players, survey.world, getLogger()));
            long[] said = {System.nanoTime()};
            boolean whole = survey.scan(new Traces(now.naturalBlocks()), now, claims, areas, done -> {
                if (System.nanoTime() - said[0] < 1_000_000_000L) return;
                said[0] = System.nanoTime();
                to.sendActionBar(Messages.of("progress", Messages.arg("percent", (int) (100 * done))));
            }, () -> stopping);
            if (!whole) return;
            survey.save(ledger.scan());
            ledger.write("world", survey.world, "folder", survey.folder, "dimension", survey.dimension, "players", players == null ? "" : players);
            ImageIO.write(Picture.draw(survey, Picture.FILE), "png", ledger.folder.resolve("map.png").toFile());
            report(to, survey);
        } catch (IOException | RuntimeException e) {
            failed(to, e);
        } finally {
            scan = null;
            busy.set(false);
        }
    }

    private void report(Audience to, Survey survey) {
        int all = survey.count();
        to.sendMessage(Messages.of("scanned", Messages.arg("chunks", grouped(all)), Messages.arg("world", survey.world)));
        for (Survey.Why why : Survey.Why.values()) {
            int n = survey.count(why);
            if (n > 0) to.sendMessage(square(why).append(Messages.of("line", Messages.arg("chunks", grouped(n)), Messages.arg("percent", percent(n, all)), because(why))));
        }
        Map<String, Integer> seen = new HashMap<>();
        survey.each((x, z, tile, i) -> {
            if (tile.why[i] == Survey.Why.BUILT) seen.merge(tile.detail[i], 1, Integer::sum);
        });
        if (!seen.isEmpty())
            to.sendMessage(Messages.of("traces", Messages.arg("blocks", String.join(", ", seen.entrySet().stream().sorted(Map.Entry.comparingByValue(Comparator.reverseOrder()))
                    .limit(6).map(e -> e.getKey() + " (" + grouped(e.getValue()) + ")").toList()))));
        Box frame = Picture.frame(survey);
        int[] far = {0};
        survey.each((x, z, tile, i) -> {
            if (!frame.has(x, z)) far[0]++;
        });
        if (far[0] > 0) to.sendMessage(Messages.of("far", Messages.arg("chunks", grouped(far[0]))));
        if (survey.unreadableFiles > 0) to.sendMessage(Messages.of("unreadable-files", Messages.arg("files", survey.unreadableFiles)));
        if (survey.count(Survey.Why.FREE) == 0) to.sendMessage(Messages.of("nothing-free"));
        else to.sendMessage(Messages.of("next", Messages.arg("size", bytes(survey.freeBytes())), Messages.arg("world", survey.world)));
    }

    private int why(CommandSourceStack source) {
        Location at = source.getLocation();
        Audience to = source.getSender();
        // a big world takes a moment to read
        Bukkit.getAsyncScheduler().runNow(this, t -> run(to, at.getWorld(), (a, world, ledger) -> {
            if (!Files.exists(ledger.scan())) {
                to.sendMessage(Messages.of("no-scan"));
                return;
            }
            Survey.Verdict v = Survey.load(ledger.scan()).at(at.getBlockX() >> 4, at.getBlockZ() >> 4);
            to.sendMessage(v == null ? Messages.of("here-new")
                    : square(v.why()).append(Messages.of(v.detail() == null ? "here" : "here-detail", because(v.why()), Messages.arg("detail", v.detail()))));
        }));
        return Command.SINGLE_SUCCESS;
    }

    private void map(Audience to, World world, Ledger ledger) {
        if (!Files.exists(ledger.scan())) {
            to.sendMessage(Messages.of("no-scan"));
            return;
        }
        to.sendMessage(Messages.of("map-file", Messages.arg("file", ledger.folder.resolve("map.png"))));
        if (!(to instanceof Player player)) return;
        Bukkit.getAsyncScheduler().runNow(this, t -> run(to, world, (a, w, l) -> {
            var image = Picture.draw(Survey.load(l.scan()), Picture.MAP);
            Bukkit.getGlobalRegionScheduler().run(this, g -> {
                MapView view = Bukkit.createMap(world);
                List.copyOf(view.getRenderers()).forEach(view::removeRenderer);
                view.setTrackingPosition(false);
                view.setLocked(true);
                view.addRenderer(new Picture.Renderer(image));
                ItemStack item = ItemStack.of(Material.FILLED_MAP);
                item.editMeta(MapMeta.class, m -> {
                    m.setMapView(view);
                    m.itemName(Component.text("Regain: " + world.getName()));
                });
                player.getScheduler().run(this, p -> player.getInventory().addItem(item).values()
                        .forEach(left -> player.getWorld().dropItem(player.getLocation(), left)), null);
            });
        }));
    }

    private void apply(Audience to, World world, Ledger ledger) throws IOException {
        if (busy.get()) to.sendMessage(Messages.of("busy"));
        else if (settings == null) to.sendMessage(mistake());
        else if (!Files.exists(ledger.scan())) to.sendMessage(Messages.of("no-scan"));
        else if (ledger.todo() != Ledger.Todo.NOTHING) to.sendMessage(Messages.of("waiting", world(world)));
        else if (Files.exists(ledger.removed())) to.sendMessage(Messages.of("undo-or-drop", world(world)));
        else {
            Survey survey = Survey.load(ledger.scan());
            long changed = Files.getLastModifiedTime(getDataPath().resolve("config.yml")).toMillis();
            if (System.currentTimeMillis() - survey.time > DAY || changed > survey.time) to.sendMessage(Messages.of("old-scan", world(world)));
            else if (survey.count(Survey.Why.FREE) == 0) to.sendMessage(Messages.of("nothing-free"));
            else {
                ledger.write("todo", Ledger.Todo.REMOVE);
                to.sendMessage(Messages.of("applied", Messages.arg("chunks", grouped(survey.count(Survey.Why.FREE))), world(world)));
            }
        }
    }

    private void cancel(Audience to, World world, Ledger ledger) throws IOException {
        boolean something = ledger.todo() != Ledger.Todo.NOTHING;
        if (something) {
            // work that had stopped halfway leaves land in removed/
            long[] size = new Removal(ledger.removed(), getLogger()).size();
            ledger.write("todo", Ledger.Todo.NOTHING, "chunks", size[0], "bytes", size[1]);
        }
        to.sendMessage(Messages.of(something ? "cancelled" : "nothing-waiting", world(world)));
    }

    private void undo(Audience to, World world, Ledger ledger) throws IOException {
        if (ledger.todo() != Ledger.Todo.NOTHING) to.sendMessage(Messages.of("waiting", world(world)));
        else if (!Files.exists(ledger.removed())) to.sendMessage(Messages.of("nothing-aside", world(world)));
        else {
            ledger.write("todo", Ledger.Todo.UNDO);
            to.sendMessage(Messages.of("undoing", world(world)));
        }
    }

    private void drop(Audience to, World world, Ledger ledger) {
        if (ledger.todo() != Ledger.Todo.NOTHING) to.sendMessage(Messages.of("waiting", world(world)));
        else if (!Files.exists(ledger.removed())) to.sendMessage(Messages.of("nothing-aside", world(world)));
        else if (!busy.compareAndSet(false, true)) to.sendMessage(Messages.of("busy"));
        else Bukkit.getAsyncScheduler().runNow(this, t -> {
                try {
                    delete(ledger.removed());
                    to.sendMessage(Messages.of("dropped", Messages.arg("size", bytes(ledger.number("bytes")))));
                    ledger.write("chunks", 0, "bytes", 0);
                } catch (IOException e) {
                    failed(to, e);
                } finally {
                    busy.set(false);
                }
            });
    }

    private void status(Audience to, World world) {
        run(to, world, (a, w, ledger) -> {
            String key = switch (ledger.todo()) {
                case REMOVE -> "status-apply";
                case UNDO -> "status-undo";
                case NOTHING -> Files.exists(ledger.removed()) ? "status-aside" : Files.exists(ledger.scan()) ? "status-scanned" : "status-new";
            };
            to.sendMessage(Messages.of(key, world(world), Messages.arg("chunks", grouped(ledger.number("chunks"))), Messages.arg("size", bytes(ledger.number("bytes")))));
        });
    }

    private Component mistake() {
        return Component.text("config.yml: " + mistake, NamedTextColor.RED);
    }

    private static Component square(Survey.Why why) {
        return Component.text().content("■ ").color(TextColor.color(Picture.colour(why))).build();
    }

    private static ComponentLike because(Survey.Why why) {
        return Messages.piece("why", "why-" + why.name().toLowerCase(Locale.ROOT));
    }

    private static ComponentLike world(World world) {
        return Messages.arg("world", world.getKey().asString());
    }

    private static boolean named(World world, String name) {
        return world.getName().equals(name) || world.getKey().asString().equals(name);
    }

    private Ledger ledger(World world) throws IOException {
        return Ledger.open(getDataPath().resolve("worlds").resolve(world.getKey().asString().replaceAll("[:/]", "_")));
    }

    private List<Ledger> ledgers() throws IOException {
        List<Ledger> ledgers = new ArrayList<>();
        Path worlds = getDataPath().resolve("worlds");
        if (!Files.isDirectory(worlds)) return ledgers;
        try (var all = Files.newDirectoryStream(worlds)) {
            for (Path p : all) if (Files.isDirectory(p)) ledgers.add(Ledger.open(p));
        }
        return ledgers;
    }

    private static void delete(Path folder) throws IOException {
        if (!Files.exists(folder)) return;
        try (var all = Files.walk(folder)) {
            for (Path p : all.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }

    static String grouped(long n) {
        return String.format(Locale.ROOT, "%,d", n).replace(',', ' ');
    }

    static String percent(int n, int all) {
        double p = 100.0 * n / all;
        return p > 0 && p < 1 ? "<1" : String.valueOf(Math.round(p));
    }

    static String bytes(long n) {
        if (n >= 1 << 30) return String.format(Locale.ROOT, "%.1f GB", n / 1073741824.0);
        return n >= 1 << 20 ? (n >> 20) + " MB" : Math.ceilDiv(n, 1024L) + " KB";
    }
}
