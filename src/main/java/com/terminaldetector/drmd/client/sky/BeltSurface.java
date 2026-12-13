package com.terminaldetector.drmd.client.sky;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** CPU-only catalogue mesher. Zero means air, all other values are opaque palette keys. */
final class BeltSurface {
    static final int LIGHT = 1 << 24;
    static final int SOLID = 1 << 25;
    static final int DISTANT_STEP = 3;
    record Cell(int x, int y, int z, int material) {}
    record Quad(int face, int x0, int y0, int z0, int x1, int y1, int z1, int material) {}
    private final int[] min = new int[3], size = new int[3];
    private final int[] palette;

    BeltSurface(List<Cell> cells) {
        if (cells.isEmpty()) throw new IllegalArgumentException("Empty orbital design");
        Arrays.fill(min, Integer.MAX_VALUE);
        int[] max = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (var c : cells) {
            min[0] = Math.min(min[0], c.x); min[1] = Math.min(min[1], c.y); min[2] = Math.min(min[2], c.z);
            max[0] = Math.max(max[0], c.x); max[1] = Math.max(max[1], c.y); max[2] = Math.max(max[2], c.z);
        }
        // Only authored prototypes reach the catalogue. Never allocate a world-coordinate volume.
        for (int i = 0; i < 3; i++) {
            size[i] = max[i] - min[i] + 1;
            if (size[i] < 1 || size[i] > 128) throw new IllegalArgumentException("Invalid orbital design extent");
        }
        palette = new int[size[0] * size[1] * size[2]];
        for (var c : cells) {
            int at = index(c.x - min[0], c.y - min[1], c.z - min[2]);
            if (palette[at] != 0 || c.material == 0) throw new IllegalArgumentException("Invalid orbital cell");
            palette[at] = c.material;
        }
    }

    private int index(int x, int y, int z) { return x + size[0] * (y + size[1] * z); }
    double centre(int axis) { return min[axis] + size[axis] * .5; }
    double radius() { return .5 * Math.sqrt(size[0]*size[0] + size[1]*size[1] + size[2]*size[2]); }

    /** Aggregate only below one pixel per group. Preserve outer dimensions and signal lights. */
    private int[] reduce(int[] n) {
        int step = DISTANT_STEP;
        int[] reduced = new int[n[0] * n[1] * n[2]], samples = new int[step * step * step];
        int out = 0;
        for (int z = 0; z < size[2]; z += step) for (int y = 0; y < size[1]; y += step)
            for (int x = 0; x < size[0]; x += step) {
                int count = 0, light = 0;
                for (int k = z; k < Math.min(size[2], z + step); k++)
                    for (int j = y; j < Math.min(size[1], y + step); j++)
                        for (int i = x; i < Math.min(size[0], x + step); i++) {
                            int key = palette[index(i,j,k)];
                            if (key == 0) continue;
                            samples[count++] = key;
                            if ((key & LIGHT) != 0) light = key;
                        }
                if (light != 0) reduced[out] = light;
                else if (count > 0) {
                    Arrays.sort(samples, 0, count);
                    int best = 0;
                    for (int i = 0, j; i < count; i = j) {
                        j = i + 1;
                        while (j < count && samples[j] == samples[i]) j++;
                        if (j - i > best) { best = j - i; reduced[out] = samples[i]; }
                    }
                }
                out++;
            }
        return reduced;
    }

    /** Merge coplanar rectangles of the same exposed material, including the inside of open docks. */
    List<Quad> quads(boolean distant) {
        int step = distant ? DISTANT_STEP : 1;
        int[] n = {Math.ceilDiv(size[0],step),Math.ceilDiv(size[1],step),Math.ceilDiv(size[2],step)};
        int[] data = distant ? reduce(n) : palette;
        int[] stride = {1, n[0], n[0] * n[1]};
        int[] low = new int[3], high = new int[3];
        var output = new ArrayList<Quad>();
        for (int face = 0; face < 6; face++) {
            int axis = face / 2, u = (axis+1)%3, v = (axis+2)%3;
            int width = n[u], height = n[v], sign = (face & 1) == 1 ? 1 : -1;
            int[] mask = new int[width * height];
            // Within a facing, emit deeper surfaces first for the non-depth-writing sky pass.
            for (int slice = 0; slice < n[axis]; slice++) {
                int plane = sign > 0 ? slice : n[axis] - 1 - slice;
                boolean rim = slice == n[axis] - 1;
                for (int j = 0; j < height; j++) for (int i = 0; i < width; i++) {
                    int at = plane * stride[axis] + j * stride[v] + i * stride[u];
                    mask[j * width + i] = rim || data[at + sign * stride[axis]] == 0 ? data[at] : 0;
                }
                for (int j = 0; j < height; j++) for (int i = 0; i < width; i++) {
                    int start = j * width + i, material = mask[start];
                    if (material == 0) continue;
                    int w = 1, h = 1;
                    while (i+w < width && mask[start+w] == material) w++;
                    rows: while (j+h < height) {
                        for (int k = 0; k < w; k++)
                            if (mask[start + h*width + k] != material) break rows;
                        h++;
                    }
                    for (int row = 0; row < h; row++)
                        Arrays.fill(mask, start + row*width, start + row*width + w, 0);
                    low[axis] = high[axis] = min[axis] + Math.min(size[axis], (plane + (face & 1)) * step);
                    low[u] = min[u] + i*step;
                    low[v] = min[v] + j*step;
                    high[u] = min[u] + Math.min(size[u], (i+w)*step);
                    high[v] = min[v] + Math.min(size[v], (j+h)*step);
                    output.add(new Quad(face,low[0],low[1],low[2],high[0],high[1],high[2],material));
                    i += w - 1;
                }
            }
        }
        return output;
    }
}
