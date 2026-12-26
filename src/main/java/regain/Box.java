package regain;

/** A rectangle of chunks, corners included. */
record Box(int x1, int z1, int x2, int z2) {

    static Box blocks(int ax, int az, int bx, int bz) {
        return new Box(Math.min(ax, bx) >> 4, Math.min(az, bz) >> 4, Math.max(ax, bx) >> 4, Math.max(az, bz) >> 4);
    }

    static Box around(int x, int z, int chunks) {
        return new Box((x >> 4) - chunks, (z >> 4) - chunks, (x >> 4) + chunks, (z >> 4) + chunks);
    }

    boolean has(int x, int z) {
        return x >= x1 && x <= x2 && z >= z1 && z <= z2;
    }
}
