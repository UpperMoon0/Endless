package com.nstut.endless.testing.renderer;

import java.util.Optional;

/** Read the loaded mod metadata independently of the Gradle dependency selector. */
public final class RendererVersion {
    private RendererVersion() {}

    public static String loaded(String id) {
        try {
            Class<?> loader;
            try {
                loader = Class.forName("net.fabricmc.loader.api.FabricLoader");
            } catch (ClassNotFoundException neo) {
                loader = Class.forName("net.neoforged.fml.loading.LoadingModList");
                Object list = loader.getMethod("get").invoke(null);
                Object file = loader.getMethod("getModFileById", String.class).invoke(list, id);
                for (Object mod : (Iterable<?>) file.getClass().getMethod("getMods").invoke(file)) {
                    if (id.equals(mod.getClass().getMethod("getModId").invoke(mod)))
                        return mod.getClass().getMethod("getVersion").invoke(mod).toString();
                }
                throw new IllegalStateException("Missing loaded " + id + " metadata");
            }
            Object fabric = loader.getMethod("getInstance").invoke(null);
            Object container = ((Optional<?>) loader.getMethod("getModContainer", String.class)
                .invoke(fabric, id)).orElseThrow();
            Object meta = Class.forName("net.fabricmc.loader.api.ModContainer")
                .getMethod("getMetadata").invoke(container);
            Object version = Class.forName("net.fabricmc.loader.api.metadata.ModMetadata")
                .getMethod("getVersion").invoke(meta);
            return (String) Class.forName("net.fabricmc.loader.api.Version")
                .getMethod("getFriendlyString").invoke(version);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot inspect loaded renderer " + id, e);
        }
    }
}
