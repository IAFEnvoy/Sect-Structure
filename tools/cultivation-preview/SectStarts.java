import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.world.level.chunk.storage.RegionFileVersion;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Export saved primary sect starts within a north-up map's half-open block bounds. Run with the mod's runtime classpath. */
public class SectStarts {
    private static final List<String> TIERS = List.of("small", "medium", "large", "enormous");

    public static void main(String[] args) throws IOException {
        if (args.length != 6) throw new IllegalArgumentException("SectStarts <world> <minX> <minZ> <endX> <endZ> <output.csv>");
        Path regions = Path.of(args[0], "dimensions", "sect", "cultivation", "region");
        if (!Files.isDirectory(regions)) throw new IOException("Missing cultivation region directory: " + regions);
        int xmin = Integer.parseInt(args[1]), zmin = Integer.parseInt(args[2]);
        int xmax = Integer.parseInt(args[3]), zmax = Integer.parseInt(args[4]);
        try (var out = Files.newBufferedWriter(Path.of(args[5])); var files = Files.newDirectoryStream(regions, "r.*.*.mca")) {
            out.write("type,chunk_x,chunk_z,block_x,block_z\n");
            for (Path path : files) {
                String[] parts = path.getFileName().toString().split("\\.");
                int west = Integer.parseInt(parts[1]) * 32, north = Integer.parseInt(parts[2]) * 32;
                if ((west + 32) * 16 <= xmin || west * 16 >= xmax || (north + 32) * 16 <= zmin || north * 16 >= zmax) continue;
                try (var file = new RandomAccessFile(path.toFile(), "r")) {
                    for (int i = 0; i < 1024; i++) {
                        int cx = west + i % 32, cz = north + i / 32, x = cx * 16 + 8, z = cz * 16 + 8;
                        if (x < xmin || x >= xmax || z < zmin || z >= zmax) continue;
                        file.seek(i * 4L);
                        int sector = file.readInt() >>> 8;
                        if (sector == 0) continue;
                        file.seek(sector * 4096L);
                        var starts = readStarts(file, regions, cx, cz);
                        for (String tier : TIERS) {
                            String id = "sect:" + tier;
                            var start = starts.getCompoundOrEmpty(id);
                            if (id.equals(start.getStringOr("id", "")) && !start.getListOrEmpty("Children").isEmpty())
                                out.write(tier + "," + cx + "," + cz + "," + x + "," + z + "\n");
                        }
                    }
                }
            }
        }
    }

    private static CompoundTag readStarts(RandomAccessFile file, Path regions, int cx, int cz) throws IOException {
        int length = file.readInt(), flags = file.readUnsignedByte();
        var format = RegionFileVersion.fromId(flags & 127);
        if (format == null || length < 1 || length - 1 > file.length() - file.getFilePointer())
            throw new IOException("Invalid chunk header at " + cx + ", " + cz);
        byte[] payload = new byte[length - 1];
        file.readFully(payload);
        try (var raw = (flags & 128) != 0 ? Files.newInputStream(regions.resolve("c." + cx + "." + cz + ".mcc"))
                : new ByteArrayInputStream(payload);
             var in = new DataInputStream(format.wrap(raw))) {
            var fields = new CollectFields(new FieldSelector("structures", CompoundTag.TYPE, "starts"));
            NbtIo.parse(in, fields, NbtAccounter.unlimitedHeap());
            return ((CompoundTag) fields.getResult()).getCompoundOrEmpty("structures").getCompoundOrEmpty("starts");
        }
    }
}
