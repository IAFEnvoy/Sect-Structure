package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Name;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasTranslations;
import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker.Kind;
import com.iafenvoy.mxt.sect.registry.SectStructurePieceTypes;
import com.iafenvoy.mxt.sect.world.structure.StructureSnow;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainSect.Peak;
import com.voxelutopia.ultramarine.world.block.RoofTiles;
import com.voxelutopia.ultramarine.world.block.SnowRoofRidge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.TemplateStructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.levelgen.structure.templatesystem.JigsawReplacementProcessor;
import net.minecraft.world.level.storage.TagValueInput;
import org.jspecify.annotations.Nullable;

public final class MountainHall extends TemplateStructurePiece {
    private final @Nullable Name peakTerms;
    private final boolean pregraded;
    private final boolean separateFloor;
    private final @Nullable Peak peakSchool;
    private final String savedName;

    public static MountainHall onPlatform(StructureTemplateManager templates, Identifier id, BlockPos origin, Rotation rotation,
                                          @Nullable Name peakTerms, @Nullable Peak peakSchool) {
        return new MountainHall(templates, id, origin, rotation, peakTerms, peakSchool, true);
    }

    MountainHall(StructureTemplateManager templates, Identifier id, BlockPos origin, Rotation rotation, @Nullable Name peakTerms,
                 @Nullable Peak peakSchool) {
        this(templates, id, origin, rotation, peakTerms, peakSchool, false);
    }

    private MountainHall(StructureTemplateManager templates, Identifier id, BlockPos origin, Rotation rotation, @Nullable Name peakTerms,
                 @Nullable Peak peakSchool, boolean pregraded) {
        super(SectStructurePieceTypes.MOUNTAIN_HALL.get(), 0, templates, id, id.toString(),
                settings(rotation), origin);
        this.peakTerms = peakTerms;
        this.peakSchool = peakSchool;
        this.savedName = "";
        this.pregraded = pregraded;
        this.separateFloor = pregraded;
    }

    public MountainHall(StructureTemplateManager templates, CompoundTag tag) {
        super(SectStructurePieceTypes.MOUNTAIN_HALL.get(), tag, templates, ignored ->
                settings(Rotation.valueOf(tag.getStringOr("Rot", "NONE"))));
        this.peakTerms = tag.read("peak_terms", Name.CODEC).orElse(null);
        this.peakSchool = tag.read("peak_school", Peak.CODEC).orElse(null);
        this.savedName = tag.getStringOr("peak_name", "");
        this.pregraded = tag.getBooleanOr("pregraded", false);
        this.separateFloor = tag.getBooleanOr("separate_floor", false);
    }

    private static StructurePlaceSettings settings(Rotation rotation) {
        return new StructurePlaceSettings().setRotation(rotation).addProcessor(JigsawReplacementProcessor.INSTANCE);
    }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        super.addAdditionalSaveData(context, tag);
        if (peakTerms != null) tag.store("peak_terms", Name.CODEC, peakTerms);
        if (peakSchool != null) tag.putString("peak_school", peakSchool.getSerializedName());
        String name = peakName(context.resourceManager());
        if (!name.isEmpty()) tag.putString("peak_name", name);
        tag.putString("Rot", this.placeSettings.getRotation().name());
        if (this.pregraded) tag.putBoolean("pregraded", true);
        if (this.separateFloor) tag.putBoolean("separate_floor", true);
    }

    // Local layers 0 and 1 are ballast. Layer 2 also contains garden beds, ponds,
    // lighting, timber interiors and jigsaw thresholds, not just exterior masonry.
    private static final StructureProcessor SHELL = new StructureProcessor() {
        @Override
        public @Nullable StructureBlockInfo processBlock(LevelReader level, BlockPos origin, BlockPos pivot,
                StructureBlockInfo original, StructureBlockInfo placed, StructurePlaceSettings settings) {
            int y = original.pos().getY();
            if (y < 2) return null;
            var state = original.state();
            if (y == 2 && (state.is(Blocks.ANDESITE) || state.is(Blocks.POLISHED_ANDESITE)
                    || state.is(Blocks.STONE_BRICKS) || state.is(Blocks.SMOOTH_STONE))) return null;
            return placed;
        }

        @Override
        protected StructureProcessorType<?> getType() {
            throw new UnsupportedOperationException("Local mountain shell processor");
        }
    };

    @Override
    public void postProcess(WorldGenLevel level, StructureManager manager, ChunkGenerator generator, RandomSource random,
                            BoundingBox bounds, ChunkPos chunk, BlockPos pivot) {
        if (this.pregraded) {
            StructureSnow.allowSnow(level, () -> {
                var settings = this.placeSettings.copy().setBoundingBox(bounds);
                if (this.separateFloor) settings.addProcessor(SHELL);
                this.template.placeInWorld(level, this.templatePosition, pivot, settings, random, 2);
                String label = label(level.getLevel().getServer().getResourceManager());
                if (!label.isEmpty()) placeSign(level, bounds, label);
            });
            return;
        }
        // Neighboring chunks can place portions of the same hall concurrently.
        StructureSnow.allowSnow(level, () -> {
            BlockPos.MutableBlockPos footing = new BlockPos.MutableBlockPos();
            for (int x = Math.max(bounds.minX(), boundingBox.minX()); x <= Math.min(bounds.maxX(), boundingBox.maxX()); x++) {
                for (int z = Math.max(bounds.minZ(), boundingBox.minZ()); z <= Math.min(bounds.maxZ(), boundingBox.maxZ()); z++) {
                    boolean pier = (x - boundingBox.minX()) % 5 == 0 && (z - boundingBox.minZ()) % 5 == 0;
                    for (int depth = 1; depth <= (pier ? 4 : 2); depth++) {
                        footing.set(x, templatePosition.getY() - depth, z);
                        if (level.isOutsideBuildHeight(footing)) break;
                        var state = level.getBlockState(footing);
                        if (state.isFaceSturdy(level, footing, Direction.UP) || !state.getFluidState().isEmpty()) break;
                        level.setBlock(footing, Blocks.ANDESITE.defaultBlockState(), 2);
                    }
                }
            }
            this.template.placeInWorld(level, this.templatePosition, pivot, this.placeSettings.copy().setBoundingBox(bounds), random, 2);
            String label = label(level.getLevel().getServer().getResourceManager());
            if (!label.isEmpty()) placeSign(level, bounds, label);
            var roof = new BlockPos.MutableBlockPos();
            for (int x = Math.max(bounds.minX(), boundingBox.minX()); x <= Math.min(bounds.maxX(), boundingBox.maxX()); x++) {
                for (int z = Math.max(bounds.minZ(), boundingBox.minZ()); z <= Math.min(bounds.maxZ(), boundingBox.maxZ()); z++) {
                    roof.set(x, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1, z);
                    if (!boundingBox.isInside(roof)) continue;
                    var state = level.getBlockState(roof);
                    if (!(state.getBlock() instanceof RoofTiles || state.getBlock() instanceof SnowRoofRidge)) continue;
                    if (level.getBiome(roof).value().getPrecipitationAt(roof, level.getSeaLevel()) != Biome.Precipitation.SNOW) continue;
                    var layers = state.getBlock() instanceof RoofTiles ? RoofTiles.SNOW_LAYERS : SnowRoofRidge.SNOW_LAYERS;
                    if (state.getValue(layers) == 0) level.setBlock(roof, state.setValue(layers, 3), 2);
                }
            }
        });
        // Keep the exposed entry strip and the gate passage clear in the same way as the approach road.
        int depth = this.template.getSize().getZ(), middle = this.template.getSize().getX() / 2;
        boolean gate = this.templateName.contains("/gate_");
        for (int z = gate ? 0 : depth - 2; z < depth; z++) {
            for (int x = middle - 2; x <= middle + 2; x++) {
                var floor = templatePosition.offset(new BlockPos(x, 2, z).rotate(placeSettings.getRotation()));
                if (bounds.isInside(floor)) StructureSnow.keepClear(level, floor);
            }
        }
    }

    @Override
    protected void handleDataMarker(String name, BlockPos pos, ServerLevelAccessor level, RandomSource random, BoundingBox bounds) {
    }

    private String peakName(ResourceManager resources) {
        if (!savedName.isEmpty() || peakTerms == null) return savedName;
        return AtlasTranslations.signText(resources, peakTerms);
    }

    public String label(ResourceManager resources) {
        String path = this.templateName.substring(this.templateName.lastIndexOf('/') + 1);
        if (path.startsWith("great_hall_")) return "宗门大殿";
        if (path.startsWith("ancestral_hall_")) return "祖师殿";
        if (path.startsWith("rear_garden_")) return "后院";
        if (path.startsWith("dining_hall_")) return "膳堂";
        if (path.startsWith("steward_office_")) return "执事堂";
        return peakName(resources);
    }

    public boolean isGate() {
        return templateName.contains("/gate_");
    }

    public boolean hasPeakName() {
        return peakTerms != null || !savedName.isEmpty();
    }

    public @Nullable Kind mapKind() {
        if (peakSchool != null) return switch (peakSchool) {
            case ALCHEMY -> Kind.ALCHEMY;
            case SWORD -> Kind.SWORD;
            case SCRIPTURE -> Kind.SCRIPTURE;
            case MEDITATION -> Kind.MEDITATION;
            case HERBALISM -> Kind.HERBALISM;
        };
        if (isGate()) return Kind.GATE;
        String family = templateName.substring(templateName.lastIndexOf('/') + 1);
        int variant = family.lastIndexOf('_');
        if (variant >= 0) family = family.substring(0, variant);
        if (hasPeakName()) return switch (family) {
            case "alchemy" -> Kind.ALCHEMY;
            case "sword" -> Kind.SWORD;
            case "scripture" -> Kind.SCRIPTURE;
            case "pavilion" -> Kind.MEDITATION;
            case "herb_garden" -> Kind.HERBALISM;
            default -> Kind.LANDMARK;
        };
        return switch (family) {
            case "great_hall" -> Kind.HALL;
            case "training_yard" -> Kind.ARENA;
            case "lodging", "tea_shelter", "wayside_pavilion", "stone_shrine" -> this.pregraded ? Kind.LANDMARK : null;
            case "ancestral_hall" -> Kind.ANCESTRAL;
            case "rear_garden" -> Kind.GARDEN;
            case "steward_office" -> Kind.STEWARD;
            case "dining_hall" -> Kind.DINING;
            default -> null;
        };
    }

    private void placeSign(WorldGenLevel level, BoundingBox bounds, String label) {
        var size = template.getSize();
        var rotation = placeSettings.getRotation();
        var pos = templatePosition.offset(new BlockPos(size.getX() / 2 - 3, 3, size.getZ() - 1).rotate(rotation));
        if (!bounds.isInside(pos)) return;
        level.setBlock(pos.below(), Blocks.CHISELED_STONE_BRICKS.defaultBlockState(), 2);
        level.setBlock(pos, Blocks.SPRUCE_SIGN.defaultBlockState().rotate(rotation), 2);
        if (level.getBlockEntity(pos) instanceof SignBlockEntity sign) {
            // Protochunk block entities lack a live level for the interactive text-update methods.
            var data = new CompoundTag();
            var text = new SignText().setMessage(1, Component.literal(label));
            data.store("front_text", SignText.DIRECT_CODEC, text);
            data.store("back_text", SignText.DIRECT_CODEC, text);
            data.putBoolean("is_waxed", true);
            sign.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
            sign.setChanged();
        }
    }
}
