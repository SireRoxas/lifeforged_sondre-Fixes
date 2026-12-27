package stilllife.ftfbridge;

import etcodehome.freeterraforged.world.worldgen.GeneratorContext;
import etcodehome.freeterraforged.world.worldgen.cell.Cell;
import etcodehome.freeterraforged.world.worldgen.cell.terrain.TerrainType;
import etcodehome.freeterraforged.world.worldgen.densityfunction.CellSampler.LookupScope;
import etcodehome.freeterraforged.world.worldgen.densityfunction.CellSampler;
import it.unimi.dsi.fastutil.HashCommon;
import java.util.Arrays;

/** FreeTerraForged's cells for a sheet of columns some blocks apart, worked out in batches instead of one by one. */
final class FarCells {
   private static final int TABLE = 32768;
   private static final ThreadLocal<FarCells> MINE = ThreadLocal.withInitial(FarCells::new);
   private final long[] keys = new long[32768];
   private final int[] at = new int[32768];
   private int stamp;
   private final int[] stamps = new int[32768];
   private Cell[] cells = new Cell[0];
   private int n;
   private float[] xs = new float[0];
   private float[] zs = new float[0];
   private Cell[] row = new Cell[0];
   private LookupScope scope;
   private int x0;
   private int z0;
   private int step;
   private Cell[] from = new Cell[0];
   private Cell[] full = new Cell[0];
   private float[] fullX = new float[0];
   private float[] fullZ = new float[0];
   private final Cell[] between = new Cell[]{new Cell(), new Cell(), new Cell(), new Cell()};
   private int turn;

   static void open(GeneratorContext ctx, int x0, int z0, int step, int n) {
      close();
      FarCells f = MINE.get();
      f.stamp++;
      f.n = 0;
      f.x0 = x0;
      f.z0 = z0;
      f.step = step;
      int half = step >> 1;
      if (step >= 8) {
         if (step == 8) {
            f.sheet(ctx, x0 + half - 24, z0 + half, 8, n + 6, n);
            f.sheet(ctx, x0 + half, z0 + half - 24, 8, n, n + 6);
         } else {
            f.sheet(ctx, x0 + half - 32, z0 + half, 16, n + 4, n);
            f.sheet(ctx, x0 + half, z0 + half - 32, 16, n, n + 4);
         }
      } else {
         f.sheet(ctx, x0 + half, z0 + half, step, n, n);
         int quarts = n * step >> 2;
         f.sheet(ctx, x0 - 24, z0, 4, quarts + 12, quarts);
         f.sheet(ctx, x0, z0 - 24, 4, quarts, quarts + 12);
      }

      f.beside(ctx, x0 + half, z0 + half, step, n, 1, 0);
      f.beside(ctx, x0 + half, z0 + half, step, n, 0, 1);
      f.scope = CellSampler.pushLookupOverride(ctx.lookup, f::find);
   }

   static void close() {
      FarCells f = MINE.get();
      if (f.scope != null) {
         try {
            f.scope.close();
         } catch (RuntimeException var2) {
         }

         f.scope = null;
      }
   }

   private void sheet(GeneratorContext ctx, int x0, int z0, int step, int n, int m0) {
      if (this.xs.length < n) {
         this.xs = new float[n];
         this.zs = new float[n];
         this.row = new Cell[n];
      }

      for (int j = 0; j < m0; j++) {
         int z = z0 + j * step;
         int m = 0;

         for (int i = 0; i < n; i++) {
            int x = x0 + i * step;
            Cell c = this.put(x, z);
            if (c != null) {
               this.xs[m] = (float)x;
               this.zs[m] = (float)z;
               this.row[m++] = c;
            }
         }

         if (m > 0) {
            ctx.heightmap.applyBatch(this.row, this.xs, this.zs, m, true, true);

            for (int ix = 0; ix < m; ix++) {
               beach(ctx, this.row[ix]);
            }
         }
      }
   }

   private void beside(GeneratorContext ctx, int x0, int z0, int step, int n, int dx, int dz) {
      if (this.from.length < n) {
         this.from = new Cell[n];
         this.full = new Cell[n];
         this.fullX = new float[n];
         this.fullZ = new float[n];
      }

      for (int j = 0; j < n; j++) {
         int z = z0 + j * step;
         int m = 0;
         int k = 0;

         for (int i = 0; i < n; i++) {
            int x = x0 + i * step;
            Cell by = this.get(x, z);
            Cell c = this.put(x + dx, z + dz);
            if (c != null) {
               if (by != null
                  && by.riverMask >= 1.0F
                  && by.riverWaterLevel <= 0.0F
                  && !by.terrain.isRiver()
                  && !by.terrain.isLake()
                  && !by.terrain.isWetland()) {
                  this.xs[m] = (float)(x + dx);
                  this.zs[m] = (float)(z + dz);
                  this.from[m] = by;
                  this.row[m++] = c;
               } else {
                  this.fullX[k] = (float)(x + dx);
                  this.fullZ[k] = (float)(z + dz);
                  this.full[k++] = c;
               }
            }
         }

         if (m > 0) {
            ctx.heightmap.applyTerrainBatch(this.row, this.xs, this.zs, m);

            for (int ix = 0; ix < m; ix++) {
               float height = this.row[ix].height;
               this.row[ix].copyFrom(this.from[ix]);
               this.row[ix].height = height;
            }
         }

         if (k > 0) {
            ctx.heightmap.applyBatch(this.full, this.fullX, this.fullZ, k, true, true);

            for (int ix = 0; ix < k; ix++) {
               beach(ctx, this.full[ix]);
            }
         }
      }
   }

   private Cell halfway(Cell a, Cell b) {
      if (a != null && b != null) {
         Cell c = this.between[this.turn = this.turn + 1 & 3];
         c.copyFrom(a);
         c.height = (a.height + b.height) * 0.5F;
         return c;
      } else {
         return null;
      }
   }

   private static void beach(GeneratorContext ctx, Cell cell) {
      if (cell.terrain == TerrainType.COAST && cell.height > ctx.levels.water && cell.height <= ctx.levels.water(5)) {
         cell.terrain = TerrainType.BEACH;
         cell.continentalness = CellSampler.computeContinentalness(cell, ctx.heightmap.levels(), ctx.heightmap.controlPoints());
      }
   }

   private Cell put(int x, int z) {
      long key = (long)x << 32 | (long)z & 4294967295L;

      int slot;
      for (slot = (int)HashCommon.mix(key) & 32767; this.stamps[slot] == this.stamp; slot = slot + 1 & 32767) {
         if (this.keys[slot] == key) {
            return null;
         }
      }

      if (this.n == this.cells.length) {
         this.cells = Arrays.copyOf(this.cells, Math.max(4096, this.n * 2));
      }

      Cell c = this.cells[this.n];
      if (c == null) {
         this.cells[this.n] = c = new Cell();
      } else {
         c.reset();
      }

      this.keys[slot] = key;
      this.stamps[slot] = this.stamp;
      this.at[slot] = this.n++;
      return c;
   }

   private Cell find(int x, int z, boolean climate) {
      Cell c = this.get(x, z);
      if (c == null && this.step == 16) {
         int ox = x - this.x0 & 15;
         int oz = z - this.z0 & 15;
         c = ox == 0 && oz == 8
            ? this.halfway(this.get(x - 8, z), this.get(x + 8, z))
            : (ox == 8 && oz == 0 ? this.halfway(this.get(x, z - 8), this.get(x, z + 8)) : null);
      }

      if (c == null && this.step >= 4) {
         int half = this.step >> 1;
         int mx = Math.floorDiv(x - this.x0, this.step) * this.step + this.x0 + half;
         int mz = Math.floorDiv(z - this.z0, this.step) * this.step + this.z0 + half;
         if (Math.abs(x - mx) + Math.abs(z - mz) > 1) {
            c = this.get(mx, mz);
         }
      }


      return c;
   }

   private Cell get(int x, int z) {
      long key = (long)x << 32 | (long)z & 4294967295L;

      for (int slot = (int)HashCommon.mix(key) & 32767; this.stamps[slot] == this.stamp; slot = slot + 1 & 32767) {
         if (this.keys[slot] == key) {
            return this.cells[this.at[slot]];
         }
      }

      return null;
   }

}
