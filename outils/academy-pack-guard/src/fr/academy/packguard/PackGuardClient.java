package fr.academy.packguard;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.class_2540;

/** Côté joueur : répond au serveur avec la version du modpack installée par Prism. */
public final class PackGuardClient implements ClientModInitializer {
    @Override public void onInitializeClient() {
        ClientLoginNetworking.registerGlobalReceiver(PackGuard.CANAL, (client, handler, buf, cb) -> {
            class_2540 out = PacketByteBufs.create();
            out.method_10814(version());
            return CompletableFuture.completedFuture(out);
        });
    }

    static String version() {
        try {
            String v = Files.readString(Paths.get("config", "academy-pack", "version.txt"), StandardCharsets.UTF_8).trim();
            return v.isEmpty() ? "inconnue" : v;
        } catch (Exception e) { return "inconnue"; }
    }
}
