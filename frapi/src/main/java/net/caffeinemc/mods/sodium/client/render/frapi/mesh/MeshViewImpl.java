
package net.caffeinemc.mods.sodium.client.render.frapi.mesh;

import java.util.function.Consumer;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.caffeinemc.mods.sodium.client.render.frapi.wrapper.ExtendedMutableQuadViewImpl;
import net.caffeinemc.mods.sodium.client.render.frapi.wrapper.ExtendedQuadViewImpl;
import net.caffeinemc.mods.sodium.client.render.frapi.wrapper.MutableQuadViewWrapper;
import net.caffeinemc.mods.sodium.client.render.frapi.wrapper.QuadViewWrapper;
import net.caffeinemc.mods.sodium.client.render.model.EncodingFormat;
import net.caffeinemc.mods.sodium.client.render.model.MutableQuadViewImpl;
import net.caffeinemc.mods.sodium.client.render.model.QuadViewImpl;
import org.jetbrains.annotations.Range;

import net.fabricmc.fabric.api.client.renderer.v1.mesh.MeshView;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadView;

public class MeshViewImpl implements MeshView {
    private static final ThreadLocal<ObjectArrayList<QuadViewWrapper>> CURSOR_POOLS = ThreadLocal.withInitial(ObjectArrayList::new);

    int[] data;
    int limit;

    MeshViewImpl() {
    }

    @Override
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int size() {
        return limit / EncodingFormat.TOTAL_STRIDE;
    }

    @Override
    public void forEach(Consumer<? super QuadView> action) {
        ObjectArrayList<QuadViewWrapper> pool = CURSOR_POOLS.get();
        QuadViewWrapper cursor;

        if (pool.isEmpty()) {
            cursor = ((ExtendedQuadViewImpl) new QuadViewImpl()).getWrapper();
        } else {
            cursor = pool.pop();
        }

        forEach(action, cursor);

        pool.push(cursor);
    }

    void forEach(Consumer<? super QuadView> action, QuadView c) {
        QuadViewImpl cursor = ((QuadViewWrapper) c).getOriginal();
        final int limit = this.limit;
        int index = 0;
        cursor.data = this.data;

        while (index < limit) {
            cursor.baseIndex = index;
            cursor.load();
            action.accept(c);
            index += EncodingFormat.TOTAL_STRIDE;
        }

        cursor.data = null;
    }

    @Override
    public void outputTo(QuadEmitter emitter) {
        MutableQuadViewWrapper emitters = ((MutableQuadViewWrapper) emitter);
        MutableQuadViewImpl e = emitters.getOriginal();
        final int[] data = this.data;
        final int limit = this.limit;
        int index = 0;

        while (index < limit) {
            System.arraycopy(data, index, e.data, e.baseIndex, EncodingFormat.TOTAL_STRIDE);
            e.load();
            emitters.transformAndEmit();
            index += EncodingFormat.TOTAL_STRIDE;
        }

        e.clear();
    }
}