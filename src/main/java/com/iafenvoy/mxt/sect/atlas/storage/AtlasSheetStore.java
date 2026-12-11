package com.iafenvoy.mxt.sect.atlas.storage;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.world.dimension.geography.ContinentCartography;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * One compressed semantic raster per continent. Only the atlas worker reads or writes these files.
 */
public final class AtlasSheetStore {
    public record Raster(byte[] packed, List<CultivationRealmPlan.Theme> themes) {
    }

    public static Raster loadOrDraw(Path dataDirectory, ContinentId id, String geographySuffix, CultivationRealmPlan plan,
                                    CultivationRealmPlan.Site site) throws IOException {
        Path path = id.storageId("raster" + geographySuffix + "_v8").withSuffix(".dat").resolveAgainst(dataDirectory);
        if (Files.isRegularFile(path)) {
            try {
                if (Files.size(path) > 600000) throw new IOException("Oversized atlas");
                byte[] packed = Files.readAllBytes(path);
                return raster(packed, unpack(packed), plan, site);
            } catch (IOException e) {
                Sect.LOGGER.warn("Redrawing unreadable atlas {}", path, e);
            }
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] pixels = plan.drawAtlas(site);
        try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
            gzip.write(pixels);
        }
        byte[] packed = bytes.toByteArray();
        Files.createDirectories(path.getParent());
        Path temp = Files.createTempFile(path.getParent(), "sheet-", ".tmp");
        try {
            Files.write(temp, packed);
            try {
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
        return raster(packed, pixels, plan, site);
    }

    private static Raster raster(byte[] packed, byte[] pixels, CultivationRealmPlan plan, CultivationRealmPlan.Site site) {
        CultivationRealmPlan.Theme[] themeValues = CultivationRealmPlan.Theme.values();
        CultivationRealmPlan.Theme[] themes = new CultivationRealmPlan.Theme[site.domainCount()];
        int remaining = themes.length;
        for (int i = 0; i < pixels.length && remaining > 0; i += 2) {
            int domain = pixels[i] - ContinentCartography.FIRST_DOMAIN;
            if (domain >= 0 && domain < themes.length && themes[domain] == null) {
                themes[domain] = themeValues[pixels[i + 1] & 3];
                remaining--;
            }
        }
        // A very small domain can be missing from the sampled overview.
        return new Raster(packed, remaining == 0 ? List.of(themes) : plan.atlasThemes(site));
    }

    public static byte[] unpack(byte[] packed) throws IOException {
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(packed))) {
            byte[] pixels = gzip.readNBytes(ContinentCartography.BYTES);
            if (pixels.length != ContinentCartography.BYTES || gzip.read() != -1)
                throw new IOException("Wrong atlas dimensions");
            return pixels;
        }
    }
}
