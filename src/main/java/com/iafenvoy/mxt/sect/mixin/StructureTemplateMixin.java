package com.iafenvoy.mxt.sect.mixin;

import com.iafenvoy.mxt.sect.world.site.RuinSkin;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(StructureTemplate.class)
public abstract class StructureTemplateMixin {
    @ModifyExpressionValue(method = "placeInWorld", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate;processBlockInfos(Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructurePlaceSettings;Ljava/util/List;Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate;)Ljava/util/List;"))
    private List<StructureTemplate.StructureBlockInfo> sect$ageTemplate(List<StructureTemplate.StructureBlockInfo> blocks) {
        return RuinSkin.decorate(blocks);
    }
}
