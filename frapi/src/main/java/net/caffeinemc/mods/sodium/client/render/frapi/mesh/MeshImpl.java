
package net.caffeinemc.mods.sodium.client.render.frapi.mesh;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.caffeinemc.mods.sodium.client.render.model.QuadViewImpl;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh;

import java.util.function.Consumer;

public class MeshImpl extends MeshViewImpl implements Mesh {
    private static final ThreadLocal<ObjectArrayList<QuadViewImpl>> CURSOR_POOLS = ThreadLocal.withInitial(ObjectArrayList::new);

    MeshImpl(int[] data) {
        this.data = data;
        limit = data.length;
    }

    MeshImpl() {}
}
