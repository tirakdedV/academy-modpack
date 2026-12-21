package fr.academy.packguard;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.class_2540;
import net.minecraft.class_2561;
import net.minecraft.class_2960;
import net.minecraft.class_3222;
import net.minecraft.class_3248;
import net.minecraft.class_5903;
import net.minecraft.class_5904;
import net.minecraft.class_2170;
import net.minecraft.server.MinecraftServer;

/** Côté serveur : vérifie la version du modpack à la connexion et prévient les joueurs quand une mise à jour sort. */
public final class PackGuard implements ModInitializer {
    public static final class_2960 CANAL = class_2960.method_60655("academy_pack", "version");
    static final Path DOSSIER = Paths.get("config", "academy-pack");
    static final Path CONF = DOSSIER.resolve("serveur.properties");

    static String url = "";
    static String versionManuelle = "";
    static boolean refuserSansMod = true;
    static int rappelMinutes = 5;
    static int verifMinutes = 2;

    static volatile String attendue;          // version publiée en vigueur
    static volatile String indexAttendu;      // empreinte de l'index publié (pack.toml [index] hash)
    static volatile String precedente, indexPrecedent;  // version d'avant, tolérée pendant GRACE_MS
    static volatile long changementMs;
    static final long GRACE_MS = 10 * 60 * 1000L;
    static final Set<UUID> enRetard = ConcurrentHashMap.newKeySet();
    static ScheduledExecutorService minuterie;
    static MinecraftServer serveur;

    @Override public void onInitialize() {
        ServerLoginConnectionEvents.QUERY_START.register((handler, server, sender, sync) ->
            sender.sendPacket(CANAL, PacketByteBufs.empty()));

        ServerLoginNetworking.registerGlobalReceiver(CANAL, (server, handler, compris, buf, sync, rep) -> {
            if (!estDedie(server)) return;
            if (!compris) {
                if (refuserSansMod) handler.method_14380(texte(
                    "§6Cobblemon Academy\n\n§fCe serveur se joue avec le §elauncher Prism Academy§f.\n"
                  + "§7Installe-le (guide sur le Discord) puis connecte-toi depuis Prism."));
                return;
            }
            String v = lire(buf);
            String idx = "";
            try { if (buf.isReadable()) idx = buf.method_19772(); } catch (Throwable ignored) {}
            String a = attendue;
            boolean indexOk = !idx.isEmpty() && indexAttendu != null && idx.equalsIgnoreCase(indexAttendu);
            boolean grace = System.currentTimeMillis() - changementMs < GRACE_MS
                && ((precedente != null && precedente.equals(v)) || (!idx.isEmpty() && idx.equalsIgnoreCase(indexPrecedent)));
            boolean plusRecente = a != null && comparer(v, a) > 0;
            if (a != null && !a.isEmpty() && !a.equals(v) && !indexOk && !grace && !plusRecente) {
                handler.method_14380(texte(
                    "§6Modpack pas à jour\n\n§fTa version : §c" + v + "§f  —  version actuelle : §a" + a + "\n\n"
                  + "§eFerme complètement le jeu et relance-le depuis Prism.\n§7La mise à jour s'installe toute seule au lancement."));
            }
        });

        ServerPlayConnectionEvents.DISCONNECT.register((h, s) -> {
            class_3222 p = h.field_14140; if (p != null) enRetard.remove(p.method_5667());
        });

        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            if (!estDedie(s)) return;
            serveur = s;
            chargerConfig();
            attendue = versionManuelle.isEmpty() ? null : versionManuelle;
            minuterie = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "academy-pack"); t.setDaemon(true); return t; });
            minuterie.scheduleWithFixedDelay(PackGuard::verifier, 0, Math.max(1, verifMinutes), TimeUnit.MINUTES);
            minuterie.scheduleWithFixedDelay(() -> s.execute(PackGuard::rappeler), rappelMinutes, Math.max(1, rappelMinutes), TimeUnit.MINUTES);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> { if (minuterie != null) minuterie.shutdownNow(); });

        CommandRegistrationCallback.EVENT.register((d, reg, env) -> d.register(
            class_2170.method_9247("academypack")
                .requires(src -> src.method_9259(2))
                .executes(ctx -> {
                    var src = ctx.getSource();
                    chargerConfig();
                    CompletableFuture.runAsync(PackGuard::verifier).thenRun(() -> serveur.execute(() ->
                        src.method_9226(() -> texte("§6[Academy] §fVersion du modpack attendue : §a" + (attendue == null ? "aucune (vérification désactivée)" : attendue)
                            + (enRetard.isEmpty() ? "" : " §7— " + enRetard.size() + " joueur(s) à relancer")), false)));
                    return 1;
                })));
    }

    static boolean estDedie(MinecraftServer s) { return s.method_3816(); }

    static class_2561 texte(String s) { return class_2561.method_43470(s); }

    static String lire(class_2540 buf) {
        try { return buf.method_19772(); } catch (Throwable t) { return "inconnue"; }
    }

    /** Lit la version publiée (pack.toml en ligne) et prévient si elle a changé. */
    static void verifier() {
        if (url.isEmpty()) { attendue = versionManuelle.isEmpty() ? null : versionManuelle; return; }
        try {
            HttpClient c = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();
            HttpResponse<String> r = null;
            String api = versApi(url);
            if (api != null) {
                try {
                    r = c.send(HttpRequest.newBuilder(URI.create(api)).timeout(Duration.ofSeconds(15))
                        .header("Accept", "application/vnd.github.raw").header("User-Agent", "AcademyPackGuard").build(),
                        HttpResponse.BodyHandlers.ofString());
                    if (r.statusCode() != 200) r = null;
                } catch (Exception ignored) { r = null; }
            }
            if (r == null) r = c.send(HttpRequest.newBuilder(URI.create(url + (url.contains("?") ? "&" : "?") + "t=" + System.currentTimeMillis()))
                .timeout(Duration.ofSeconds(15)).header("Cache-Control", "no-cache").build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 200) return;
            Matcher m = Pattern.compile("(?m)^\\s*version\\s*=\\s*\"([^\"]+)\"").matcher(r.body());
            if (!m.find()) return;
            String nouvelle = m.group(1);
            Matcher mi = Pattern.compile("\\[index\\][^\\[]*?hash\\s*=\\s*\"([0-9a-fA-F]+)\"").matcher(r.body());
            String nouvelIndex = mi.find() ? mi.group(1).toLowerCase() : null;
            String ancienne = attendue;
            if (ancienne != null && !ancienne.equals(nouvelle)) {
                precedente = ancienne; indexPrecedent = indexAttendu; changementMs = System.currentTimeMillis();
            }
            if (nouvelIndex != null) indexAttendu = nouvelIndex;
            attendue = nouvelle;
            if (ancienne != null && !ancienne.equals(nouvelle) && serveur != null) serveur.execute(() -> annoncer(nouvelle));
        } catch (Exception e) {
            System.out.println("[Academy Pack] vérification impossible : " + e);
        }
    }

    /** raw.githubusercontent.com/proprio/depot/branche/chemin -> API GitHub (pas de cache CDN). */
    static String versApi(String u) {
        Matcher m = Pattern.compile("^https://raw\\.githubusercontent\\.com/([^/]+)/([^/]+)/([^/]+)/(.+?)(\\?.*)?$").matcher(u);
        if (!m.matches()) return null;
        return "https://api.github.com/repos/" + m.group(1) + "/" + m.group(2) + "/contents/" + m.group(4) + "?ref=" + m.group(3);
    }

    /** Compare deux versions « 1.0.7 » ; >0 si a est plus récente que b. */
    static int comparer(String a, String b) {
        try {
            String[] x = a.split("[.-]"), y = b.split("[.-]");
            for (int i = 0; i < Math.max(x.length, y.length); i++) {
                int p = i < x.length ? Integer.parseInt(x[i]) : 0, q = i < y.length ? Integer.parseInt(y[i]) : 0;
                if (p != q) return Integer.compare(p, q);
            }
        } catch (Exception e) { return 0; }
        return 0;
    }

    static void annoncer(String v) {
        for (class_3222 p : serveur.method_3760().method_14571()) enRetard.add(p.method_5667());
        rappeler();
    }

    static void rappeler() {
        if (serveur == null || enRetard.isEmpty()) return;
        String v = attendue;
        for (class_3222 p : serveur.method_3760().method_14571()) {
            if (!enRetard.contains(p.method_5667())) continue;
            p.field_13987.method_14364(new class_5903(texte("§fQuitte et relance le jeu depuis Prism")));
            p.field_13987.method_14364(new class_5904(texte("§6Mise à jour " + v)));
            p.method_7353(texte("§6§l[Academy] §eUne mise à jour du modpack (§a" + v + "§e) est disponible !\n"
                + "§fQuand tu peux, §equitte le jeu et relance-le depuis Prism§f : elle s'installe toute seule."), false);
        }
    }

    static void chargerConfig() {
        Properties p = new Properties();
        try {
            Files.createDirectories(DOSSIER);
            if (!Files.exists(CONF)) {
                String def = "# Academy Pack Guard - configuration serveur\n"
                    + "# Adresse du pack.toml publié (la version est lue dedans toutes les X minutes)\n"
                    + "url=\n"
                    + "# Version à exiger si l'adresse est vide ou injoignable (vide = pas de vérification)\n"
                    + "version=\n"
                    + "# Refuser les joueurs qui n'ont pas le launcher Prism Academy (true/false)\n"
                    + "refuserSansMod=true\n"
                    + "# Minutes entre deux vérifications de nouvelle version\n"
                    + "verifMinutes=2\n"
                    + "# Minutes entre deux rappels aux joueurs pas à jour\n"
                    + "rappelMinutes=5\n";
                Files.writeString(CONF, def, StandardCharsets.UTF_8);
            }
            try (Reader r = Files.newBufferedReader(CONF, StandardCharsets.UTF_8)) { p.load(r); }
        } catch (IOException e) { System.out.println("[Academy Pack] config illisible : " + e); }
        url = p.getProperty("url", "").trim();
        versionManuelle = p.getProperty("version", "").trim();
        refuserSansMod = !"false".equalsIgnoreCase(p.getProperty("refuserSansMod", "true").trim());
        try { verifMinutes = Integer.parseInt(p.getProperty("verifMinutes", "2").trim()); } catch (Exception ignored) {}
        try { rappelMinutes = Integer.parseInt(p.getProperty("rappelMinutes", "5").trim()); } catch (Exception ignored) {}
    }
}
