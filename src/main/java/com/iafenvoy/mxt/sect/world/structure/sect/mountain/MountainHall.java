package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.world.structure.sect.mountain.api.MountainTemplates;

import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker.Kind;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Name;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasTranslations;
import com.iafenvoy.mxt.sect.registry.SectStructurePieceTypes;
import com.iafenvoy.mxt.sect.world.structure.StructureSnow;
import com.voxelutopia.ultramarine.world.block.RoofTiles;
import com.voxelutopia.ultramarine.world.block.SnowRoofRidge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.TemplateStructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.level.storage.TagValueInput;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

public final class MountainHall extends TemplateStructurePiece {
    private final @Nullable Name peakTerms;
    private final boolean pregraded;
    private final boolean separateFloor;
    private final @Nullable Identifier peakSchool;
    private final String savedName;

    public static MountainHall onPlatform(StructureTemplateManager templates, Identifier id, BlockPos origin, Rotation rotation,
                                          @Nullable Name peakTerms, @Nullable Identifier peakSchool) {
        return new MountainHall(templates, id, origin, rotation, peakTerms, peakSchool, true);
    }

    MountainHall(StructureTemplateManager templates, Identifier id, BlockPos origin, Rotation rotation, @Nullable Name peakTerms,
                 @Nullable Identifier peakSchool) {
        this(templates, id, origin, rotation, peakTerms, peakSchool, false);
    }

    private MountainHall(StructureTemplateManager templates, Identifier id, BlockPos origin, Rotation rotation, @Nullable Name peakTerms,
                         @Nullable Identifier peakSchool, boolean pregraded) {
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
        String school = tag.getStringOr("peak_school", "");
        this.peakSchool = school.isEmpty() ? null : Identifier.tryParse(school);
        this.savedName = tag.getStringOr("peak_name", "");
        this.pregraded = tag.getBooleanOr("pregraded", false);
        this.separateFloor = tag.getBooleanOr("separate_floor", false);
    }

    private static StructurePlaceSettings settings(Rotation rotation) {
        return new StructurePlaceSettings().setRotation(rotation).addProcessor(JigsawReplacementProcessor.INSTANCE);
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, @NonNull CompoundTag tag) {
        super.addAdditionalSaveData(context, tag);
        if (this.peakTerms != null) tag.store("peak_terms", Name.CODEC, this.peakTerms);
        if (this.peakSchool != null) tag.putString("peak_school", this.peakSchool.toString());
        String name = this.peakName(context.resourceManager());
        if (!name.isEmpty()) tag.putString("peak_name", name);
        tag.putString("Rot", this.placeSettings.getRotation().name());
        if (this.pregraded) tag.putBoolean("pregraded", true);
        if (this.separateFloor) tag.putBoolean("separate_floor", true);
    }

    // Local layers 0 and 1 are ballast. Layer 2 also contains garden beds, ponds,
    // lighting, timber interiors and jigsaw thresholds, not just exterior masonry.
    private static final StructureProcessor SHELL = new StructureProcessor() {
        @Override
        public @Nullable StructureBlockInfo processBlock(@NonNull LevelReader level, @NonNull BlockPos origin, @NonNull BlockPos pivot,
                                                         StructureBlockInfo original, @NonNull StructureBlockInfo placed, @NonNull StructurePlaceSettings settings) {
            int y = original.pos().getY();
            if (y < 2) return null;
            BlockState state = original.state();
            if (y == 2 && (state.is(Blocks.ANDESITE) || state.is(Blocks.POLISHED_ANDESITE)
                    || state.is(Blocks.STONE_BRICKS) || state.is(Blocks.SMOOTH_STONE))) return null;
            return placed;
        }

        @Override
        protected @NonNull StructureProcessorType<?> getType() {
            throw new UnsupportedOperationException("Local mountain shell processor");
        }
    };

    @Override
    public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager manager, @NonNull ChunkGenerator generator, @NonNull RandomSource random,
                            @NonNull BoundingBox bounds, @NonNull ChunkPos chunk, @NonNull BlockPos pivot) {
        if (this.pregraded) {
            StructureSnow.allowSnow(level, () -> {
                StructurePlaceSettings settings = this.placeSettings.copy().setBoundingBox(bounds);
                if (this.separateFloor) settings.addProcessor(SHELL);
                this.template.placeInWorld(level, this.templatePosition, pivot, settings, random, 2);
                String label = this.label(level.getLevel().getServer().getResourceManager());
                if (!label.isEmpty()) this.placeSign(level, bounds, label);
            });
            return;
        }
        // Neighboring chunks can place portions of the same hall concurrently.
        StructureSnow.allowSnow(level, () -> {
            BlockPos.MutableBlockPos footing = new BlockPos.MutableBlockPos();
            for (int x = Math.max(bounds.minX(), this.boundingBox.minX()); x <= Math.min(bounds.maxX(), this.boundingBox.maxX()); x++) {
                for (int z = Math.max(bounds.minZ(), this.boundingBox.minZ()); z <= Math.min(bounds.maxZ(), this.boundingBox.maxZ()); z++) {
                    boolean pier = (x - this.boundingBox.minX()) % 5 == 0 && (z - this.boundingBox.minZ()) % 5 == 0;
                    for (int depth = 1; depth <= (pier ? 4 : 2); depth++) {
                        footing.set(x, this.templatePosition.getY() - depth, z);
                        if (level.isOutsideBuildHeight(footing)) break;
                        BlockState state = level.getBlockState(footing);
                        if (state.isFaceSturdy(level, footing, Direction.UP) || !state.getFluidState().isEmpty()) break;
                        level.setBlock(footing, Blocks.ANDESITE.defaultBlockState(), 2);
                    }
                }
            }
            this.template.placeInWorld(level, this.templatePosition, pivot, this.placeSettings.copy().setBoundingBox(bounds), random, 2);
            String label = this.label(level.getLevel().getServer().getResourceManager());
            if (!label.isEmpty()) this.placeSign(level, bounds, label);
            BlockPos.MutableBlockPos roof = new BlockPos.MutableBlockPos();
            for (int x = Math.max(bounds.minX(), this.boundingBox.minX()); x <= Math.min(bounds.maxX(), this.boundingBox.maxX()); x++) {
                for (int z = Math.max(bounds.minZ(), this.boundingBox.minZ()); z <= Math.min(bounds.maxZ(), this.boundingBox.maxZ()); z++) {
                    roof.set(x, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1, z);
                    if (!this.boundingBox.isInside(roof)) continue;
                    BlockState state = level.getBlockState(roof);
                    if (!(state.getBlock() instanceof RoofTiles || state.getBlock() instanceof SnowRoofRidge)) continue;
                    if (level.getBiome(roof).value().getPrecipitationAt(roof, level.getSeaLevel()) != Biome.Precipitation.SNOW)
                        continue;
                    IntegerProperty layers = state.getBlock() instanceof RoofTiles ? RoofTiles.SNOW_LAYERS : SnowRoofRidge.SNOW_LAYERS;
                    if (state.getValue(layers) == 0) level.setBlock(roof, state.setValue(layers, 3), 2);
                }
            }
        });
        // Keep the exposed entry strip and the gate passage clear in the same way as the approach road.
        int depth = this.template.getSize().getZ(), middle = this.template.getSize().getX() / 2;
        boolean gate = this.isGate();
        for (int z = gate ? 0 : depth - 2; z < depth; z++) {
            for (int x = middle - 2; x <= middle + 2; x++) {
                BlockPos floor = this.templatePosition.offset(new BlockPos(x, 2, z).rotate(this.placeSettings.getRotation()));
                if (bounds.isInside(floor)) StructureSnow.keepClear(level, floor);
            }
        }
    }

    @Override
    protected void handleDataMarker(@NonNull String name, @NonNull BlockPos pos, @NonNull ServerLevelAccessor level, @NonNull RandomSource random, @NonNull BoundingBox bounds) {
    }

    private String peakName(ResourceManager resources) {
        if (!this.savedName.isEmpty() || this.peakTerms == null) return this.savedName;
        return AtlasTranslations.signText(resources, this.peakTerms);
    }

    public String label(ResourceManager resources) {
        return switch (MountainTemplates.family(this.templateName)) {
            case "great_hall" -> "宗门大殿";
            case "side_hall" -> "配殿";
            case "ancestral_hall" -> "祖师殿";
            case "rear_garden" -> "后院";
            case "dining_hall" -> "膳堂";
            case "steward_office" -> "执事堂";
            default -> this.peakName(resources);
        };
    }

    public boolean isGate() {
        return MountainTemplates.family(this.templateName).equals("gate");
    }

    public boolean hasPeakName() {
        return this.peakTerms != null || !this.savedName.isEmpty();
    }

    public @Nullable Identifier peakSchool() {
        return this.peakSchool;
    }

    public @Nullable Kind mapKind() {
        if (this.peakSchool != null) return switch (this.peakSchool.getPath()) {
            case "alchemy" -> Kind.ALCHEMY;
            case "sword" -> Kind.SWORD;
            case "scripture" -> Kind.SCRIPTURE;
            case "meditation" -> Kind.MEDITATION;
            case "herbalism" -> Kind.HERBALISM;
            default -> null;
        };
        String family = MountainTemplates.family(this.templateName);
        if (family.equals("gate")) return Kind.GATE;
        if (this.hasPeakName()) return switch (family) {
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
        Vec3i size = this.template.getSize();
        Rotation rotation = this.placeSettings.getRotation();
        BlockPos pos = this.templatePosition.offset(new BlockPos(size.getX() / 2 - 3, 3, size.getZ() - 1).rotate(rotation));
        if (!bounds.isInside(pos)) return;
        level.setBlock(pos.below(), Blocks.CHISELED_STONE_BRICKS.defaultBlockState(), 2);
        level.setBlock(pos, Blocks.SPRUCE_SIGN.defaultBlockState().rotate(rotation), 2);
        if (level.getBlockEntity(pos) instanceof SignBlockEntity sign) {
            // Protochunk block entities lack a live level for the interactive text-update methods.
            CompoundTag data = new CompoundTag();
            SignText text = new SignText().setMessage(1, Component.literal(label));
            data.store("front_text", SignText.DIRECT_CODEC, text);
            data.store("back_text", SignText.DIRECT_CODEC, text);
            data.putBoolean("is_waxed", true);
            sign.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
            sign.setChanged();
        }
    }
}
