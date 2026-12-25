package dev.hekzory.whitehour.render.sodium;

import dev.hekzory.whitehour.render.MistHorizon;
import dev.hekzory.whitehour.render.TerrainSections;
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.util.iterator.ByteIterator;
import net.caffeinemc.mods.sodium.client.util.iterator.ReversibleByteArrayIterator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ChunkRenderList.class, remap = false)
abstract class DrawListMixin implements TerrainSections.Region {
    @Shadow @Final private RenderRegion region;
    @Shadow @Final private byte[] sectionsWithGeometry;
    @Shadow private int sectionsWithGeometryCount;
    @Unique private byte[] whitehour$visible;
    @Unique private int whitehour$count = -1;

    @Override public void whitehour$protect(MistHorizon.View view) {
        var storage = region.getStorage(DefaultTerrainRenderPasses.TRANSLUCENT);
        if (storage == null) return;
        for (int i = 0; i < sectionsWithGeometryCount; i++) {
            int index = Byte.toUnsignedInt(sectionsWithGeometry[i]);
            if (SectionRenderDataUnsafe.getSliceMask(storage.getDataPointer(index)) == 0) continue;
            TerrainSections.BACKDROP.include(view, region.getOriginX() + 16 * LocalSectionIndex.unpackX(index),
                    region.getOriginY() + 16 * LocalSectionIndex.unpackY(index),
                    region.getOriginZ() + 16 * LocalSectionIndex.unpackZ(index));
            if (TerrainSections.BACKDROP.full()) return;
        }
    }

    @Override public void whitehour$prepare(MistHorizon.View view) {
        // A previous frame may still have cached batches built from a filtered list.
        if (view != null && TerrainSections.BACKDROP.full()) {
            TerrainSections.count(sectionsWithGeometryCount, 0);
            view = null;
        }
        if (view == null && whitehour$count == -1) return;
        int kept = 0;
        boolean changed = false;
        if (view != null) {
            if (whitehour$visible == null) whitehour$visible = new byte[sectionsWithGeometry.length];
            for (int i = 0; i < sectionsWithGeometryCount; i++) {
                int index = Byte.toUnsignedInt(sectionsWithGeometry[i]);
                if (TerrainSections.BACKDROP.hides(view, region.getOriginX() + 16 * LocalSectionIndex.unpackX(index),
                        region.getOriginY() + 16 * LocalSectionIndex.unpackY(index),
                        region.getOriginZ() + 16 * LocalSectionIndex.unpackZ(index))) continue;
                changed |= whitehour$visible[kept] != (byte) index;
                whitehour$visible[kept++] = (byte) index;
            }
            TerrainSections.count(sectionsWithGeometryCount, sectionsWithGeometryCount - kept);
        }
        // -1 delegates to Sodium, including when leaving the bank. Compare
        // indices too, since strafing can swap two sections at equal count.
        int next = view == null || kept == sectionsWithGeometryCount ? -1 : kept;
        if (next != whitehour$count || next >= 0 && changed) region.clearAllCachedBatches();
        whitehour$count = next;
    }

    @Inject(method = "sectionsWithGeometryIterator", at = @At("HEAD"), cancellable = true)
    private void whitehour$geometry(boolean reverse, CallbackInfoReturnable<ByteIterator> result) {
        if (whitehour$count >= 0) {
            result.setReturnValue(whitehour$count == 0 ? null
                    : new ReversibleByteArrayIterator(whitehour$visible, whitehour$count, reverse));
        }
    }
}
