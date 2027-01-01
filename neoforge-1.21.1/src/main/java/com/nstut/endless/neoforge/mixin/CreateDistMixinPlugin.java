package com.nstut.endless.neoforge.mixin;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Applies the missing client-only boundary to pinned Create's symmetry renderer methods. */
public final class CreateDistMixinPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".JourneySurfaceMixin")
                || mixinClassName.endsWith(".JourneyCeilingMixin")
                || mixinClassName.endsWith(".JourneyChunkAccessor")
                || mixinClassName.endsWith(".JourneyWaypointMixin")
                || mixinClassName.endsWith(".JourneyBlockMixin")
                || mixinClassName.endsWith(".JourneySliceMixin")
                || mixinClassName.endsWith(".JourneyCaveMixin")) {
            var map = net.neoforged.fml.loading.LoadingModList.get().getModFileById("journeymap");
            return map != null && map.getMods().stream().anyMatch(mod ->
                mod.getModId().equals("journeymap") && mod.getVersion().toString().equals("1.21.1-6.0.12"));
        }
        if (mixinClassName.endsWith(".XaeroMiniMixin")) {
            var map = net.neoforged.fml.loading.LoadingModList.get().getModFileById("xaerominimap");
            return map != null && map.getMods().stream().anyMatch(mod ->
                mod.getModId().equals("xaerominimap") && mod.getVersion().toString().equals("26.6.0"));
        }
        if (mixinClassName.endsWith(".XaeroMissingHeightMixin")) {
            var mods = net.neoforged.fml.loading.LoadingModList.get();
            var world = mods.getModFileById("xaeroworldmap");
            var mini = mods.getModFileById("xaerominimap");
            // The two UIs exchange a sentinel. Change it only when both sides are known.
            return world != null && world.getMods().stream().anyMatch(mod ->
                mod.getModId().equals("xaeroworldmap") && mod.getVersion().toString().equals("1.47.0"))
                && (mini == null || mini.getMods().stream().anyMatch(mod ->
                    mod.getModId().equals("xaerominimap") && mod.getVersion().toString().equals("26.6.0")));
        }
        if (mixinClassName.endsWith(".XaeroTextureMixin")
                || mixinClassName.endsWith(".XaeroPixelMixin") || mixinClassName.endsWith(".XaeroArchiveMixin")
                || mixinClassName.endsWith(".XaeroRoofMixin") || mixinClassName.endsWith(".XaeroLayerMixin")
                || mixinClassName.endsWith(".XaeroWriterMixin")) {
            var map = net.neoforged.fml.loading.LoadingModList.get().getModFileById("xaeroworldmap");
            return map != null && map.getMods().stream().anyMatch(mod ->
                mod.getModId().equals("xaeroworldmap") && mod.getVersion().toString().equals("1.47.0"));
        }
        boolean drawProbe = mixinClassName.endsWith(".SableDrawProbeMixin");
        if (drawProbe && System.getProperty("endless.test.airborne") == null) return false;
        if (drawProbe || mixinClassName.endsWith(".SableBoundsMixin")) {
            var sable = net.neoforged.fml.loading.LoadingModList.get().getModFileById("sable");
            return sable != null && sable.getMods().stream().anyMatch(mod ->
                mod.getModId().equals("sable") && mod.getVersion().toString().equals("2.0.7"));
        }
        if (!mixinClassName.endsWith(".Ae2ChunkLoadStateMixin")) return true;
        return supportsAe2();
    }

    public static boolean supportsAe2() {
        // Private menu and SavedData layouts verified against this exact AE2 artifact.
        var file = net.neoforged.fml.loading.LoadingModList.get().getModFileById("ae2");
        return file != null && file.getMods().stream().anyMatch(mod ->
            mod.getModId().equals("ae2") && mod.getVersion().toString().equals("19.2.20"));
    }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (FMLLoader.getDist().isClient() || !mixinClassName.endsWith(".CreateSymmetryMirrorDistMixin")) return;
        // SymmetryMirror's equals/hashCode are valid native value methods. NeoForge's IDE
        // component validation reflects all signatures, including this unannotated renderer.
        // Do not disable validation or change the native mirror's data/geometry semantics.
        targetClass.methods.removeIf(method -> method.name.equals("applyModelTransform")
            && method.desc.equals("(Lcom/mojang/blaze3d/vertex/PoseStack;)V"));
    }
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
