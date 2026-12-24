package mclauncher.ui;

import mclauncher.db.InstanceRepository;
import mclauncher.model.Instance;
import mclauncher.util.IconImages;

import javax.swing.ImageIcon;
import java.util.HashMap;
import java.util.Map;

/** Caché de iconos de instancia por tamaño. */
final class InstanceIcons {
    private final InstanceRepository repo;
    private final Map<String, ImageIcon> cache = new HashMap<>();

    InstanceIcons(InstanceRepository repo) { this.repo = repo; }

    ImageIcon get(Instance inst, int size) {
        String key = inst.id + ":" + size + ":" + inst.updatedAt + ":" + inst.name;
        return cache.computeIfAbsent(key, k -> new ImageIcon(IconImages.render(inst.id, inst.name, repo.iconFile(inst), size)));
    }

    /** Para las tarjetas del inicio (ver {@link IconImages#logo}). */
    ImageIcon logo(Instance inst, int maxW, int maxH) {
        String key = inst.id + ":logo" + maxW + "x" + maxH + ":" + inst.updatedAt + ":" + inst.name;
        return cache.computeIfAbsent(key, k -> new ImageIcon(IconImages.logo(inst.id, inst.name, repo.iconFile(inst), maxW, maxH)));
    }

    void clear() { cache.clear(); }
}
