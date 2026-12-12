
package net.caffeinemc.mods.sodium.client.render.frapi.mesh;

import net.caffeinemc.mods.sodium.client.render.frapi.wrapper.ExtendedMutableQuadViewImpl;
import net.caffeinemc.mods.sodium.client.render.model.EncodingFormat;
import net.caffeinemc.mods.sodium.client.render.model.MutableQuadViewImpl;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableMesh;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;

import java.util.function.Consumer;

public class MutableMeshImpl extends MeshViewImpl implements MutableMesh {
    private final MutableQuadViewImpl emitter = new MutableQuadViewImpl() {
    @Override
    public void emitDirectly() {
        computeGeometry();
        limit += EncodingFormat.TOTAL_STRIDE;
        ensureCapacity(EncodingFormat.TOTAL_STRIDE);
        baseIndex = limit;
    }
};

    public MutableMeshImpl() {
        data = new int[8 * EncodingFormat.TOTAL_STRIDE];
        limit = 0;

        ensureCapacity(EncodingFormat.TOTAL_STRIDE);
        emitter.data = data;
        emitter.baseIndex = limit;
        emitter.clear();
    }

    private void ensureCapacity(int stride) {
        if (stride > data.length - limit) {
            final int[] bigger = new int[data.length * 2];
            System.arraycopy(data, 0, bigger, 0, limit);
            data = bigger;
            emitter.data = data;
        }
    }

    @Override
    public QuadEmitter emitter() {
        emitter.clear();
        return ((ExtendedMutableQuadViewImpl) emitter).getWrapper();
    }

    @Override
    public void forEachMutable(Consumer<? super MutableQuadView> action) {
        forEach((a) -> action.accept((MutableQuadView) a), ((ExtendedMutableQuadViewImpl) emitter).getWrapper());
        emitter.data = data;
        emitter.baseIndex = limit;
    }

    @Override
    public Mesh immutableCopy() {
        final int[] packed = new int[limit];
        System.arraycopy(data, 0, packed, 0, limit);
        return new MeshImpl(packed);
    }

    @Override
    public void clear() {
        limit = 0;
        emitter.baseIndex = limit;
        emitter.clear();
    }
}
