package net.caffeinemc.mods.sodium.client;

import net.caffeinemc.mods.sodium.client.mesh.Faces;
import net.caffeinemc.mods.sodium.client.mesh.GreedyMesher;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Builds made up terrain sections the way a chunk builder does: find the visible faces of every block, then
 * merge them. Closer to what chunk building really costs than a plain arithmetic loop, and it runs once on
 * one thread and once on all of them to see how well the CPU scales.
 */
public final class MercurizerCpuProbe {
    private static final int SECTIONS = 48;
    private static final int WARMUP_ROUNDS = 3;
    private static final int ROUNDS = 7;

    public static final class Result {
        public double singleSectionsPerMs;
        public double multiSectionsPerMs;
        public int threads;
        public double cov;
    }

    // sections per ms on one thread, scaled to the range of the old CPU number so existing thresholds keep their meaning
    private static final double SCORE_PER_SECTION = 51.0;

    private MercurizerCpuProbe() {}

    public static double score(Result result) {
        return result.singleSectionsPerMs > 0 ? result.singleSectionsPerMs * SCORE_PER_SECTION : 1.0;
    }

    public static Result run() {
        int[][] sections = new int[SECTIONS][];
        for (int i = 0; i < SECTIONS; i++) sections[i] = terrain(i);

        Result result = new Result();
        long[] single = new long[ROUNDS];
        Worker worker = new Worker();
        for (int r = -WARMUP_ROUNDS; r < ROUNDS; r++) {
            long start = System.nanoTime();
            for (int[] s : sections) worker.build(s);
            if (r >= 0) single[r] = System.nanoTime() - start;
        }
        result.singleSectionsPerMs = SECTIONS / (median(single) / 1_000_000.0);

        int threads = Math.max(1, Runtime.getRuntime().availableProcessors());
        result.threads = threads;
        ExecutorService pool = Executors.newFixedThreadPool(threads, r -> {
            Thread t = new Thread(r, "Mercurizer benchmark");
            t.setDaemon(true);
            return t;
        });
        long[] multi = new long[ROUNDS];
        try {
            for (int r = -WARMUP_ROUNDS; r < ROUNDS; r++) {
                long start = System.nanoTime();
                List<Future<?>> jobs = new ArrayList<>();
                for (int t = 0; t < threads; t++) {
                    jobs.add(pool.submit(() -> {
                        Worker w = new Worker();
                        for (int[] s : sections) w.build(s);
                    }));
                }
                for (Future<?> job : jobs) job.get();
                if (r >= 0) multi[r] = System.nanoTime() - start;
            }
        } catch (Exception e) {
            Thread.currentThread().interrupt();
        } finally {
            pool.shutdownNow();
        }
        result.multiSectionsPerMs = (double) SECTIONS * threads / (median(multi) / 1_000_000.0);
        result.cov = Math.max(MercurizerBenchmark.coefficientOfVariation(single), MercurizerBenchmark.coefficientOfVariation(multi));
        return result;
    }

    // rolling hills with a few block kinds and some caves, so faces are partly mergeable like real terrain
    private static int[] terrain(int seed) {
        int[] blocks = new int[4096];
        long rng = seed * 0x9E3779B97F4A7C15L + 1;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int height = 6 + (int) (4 * Math.sin((x + seed) * 0.4) + 3 * Math.cos((z - seed) * 0.3));
                for (int y = 0; y < 16; y++) {
                    rng = rng * 6364136223846793005L + 1442695040888963407L;
                    int block;
                    if (y > height) block = 0;
                    else if (y == height) block = 1;
                    else if (y > height - 3) block = 2;
                    else block = ((rng >>> 60) == 0) ? 0 : 3 + (int) ((rng >>> 58) & 1);
                    blocks[Faces.index(x, y, z)] = block;
                }
            }
        }
        return blocks;
    }

    private static final class Worker {
        private final int[][] ids = new int[6][4096];
        private final GreedyMesher mesher = new GreedyMesher();
        private int quads;

        void build(int[] blocks) {
            for (int[] face : ids) Arrays.fill(face, 0);
            for (int x = 0; x < 16; x++) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        int block = blocks[Faces.index(x, y, z)];
                        if (block == 0) continue;
                        for (int f = 0; f < 6; f++) {
                            int nx = x + Faces.dx(f), ny = y + Faces.dy(f), nz = z + Faces.dz(f);
                            boolean open = nx < 0 || ny < 0 || nz < 0 || nx > 15 || ny > 15 || nz > 15
                                    || blocks[Faces.index(nx, ny, nz)] == 0;
                            if (open) ids[f][Faces.index(x, y, z)] = block;
                        }
                    }
                }
            }
            mesher.mesh(ids, (face, layer, u, v, w, h, id) -> quads++);
        }
    }

    private static double median(long[] samples) {
        long[] sorted = Arrays.copyOf(samples, samples.length);
        Arrays.sort(sorted);
        return sorted[sorted.length / 2];
    }
}
