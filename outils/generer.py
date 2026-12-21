#!/usr/bin/env python3
"""Génère le modpack packwiz « Cobblemon Academy » à partir de l'instance CurseForge.

Usage : python3 generer.py <dossier_source> <dossier_depot> <version>

<dossier_source> contient la copie de l'instance (mods/, resourcepacks/, config/, ...)
et minecraftinstance.json (liste des mods CurseForge avec leurs adresses de téléchargement).
"""
import hashlib, json, os, re, shutil, sys, zipfile, io
from pathlib import Path
from urllib.parse import quote, unquote

SRC, DEPOT, VERSION = Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3]
MC, FABRIC = "1.21.1", "0.18.4"
LIMITE = 95 * 1024 * 1024        # GitHub refuse les fichiers de plus de 100 Mo

# Dossiers de l'instance copiés tels quels dans le pack
DOSSIERS = ["mods", "resourcepacks", "shaderpacks", "config", "defaultconfigs", "defaults", "global_packs", "emotes", "journeymap"]
# Fichiers/dossiers jamais copiés (personnels ou temporaires)
EXCLUS = [r"^config/academy_clicker/", r"/\.archive-unpack/", r"\.bak$", r"\.log$", r"(^|/)desktop\.ini$",
          r"(^|/)Thumbs\.db$", r"^config\.zip$", r"^config/academy-pack/",
          r"^resourcepacks/Pokemusic", r"NCR-Encryption", r"username-cache", r"^config/litematica/litematica_",
          r"^config/spark/tmp/", r"^config/resourceful-config-web\.json$"]   # musiques : distribuées à part (droits d'auteur)
# Fichiers installés une seule fois (le joueur peut ensuite les modifier sans qu'ils soient écrasés)
PRESERVER = [r"^servers\.dat$", r"^config/defaultoptions/"]
# Packs de ressources CurseForge présents mais pas activés : pas besoin de les distribuer
DOSSIERS_EN_ZIP = ["Academy", "dCIM1.0.3"]
IGNORER_CF = {"Cobblemon Classic Grass Pack v2.0 MC1.21.1.zip"}


def sha(data, algo="sha256"):
    h = hashlib.new(algo); h.update(data); return h.hexdigest()


def toml_str(s):
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"') + '"'


def exclu(rel):
    return any(re.search(p, rel) for p in EXCLUS)


def main():
    inst = json.load(open(SRC / "minecraftinstance.json", encoding="utf-8"))
    cf = {}
    for a in inst["installedAddons"]:
        f = a["installedFile"]
        dossier = a.get("categorySection", {}).get("path") or "mods"
        cf[f"{dossier}/{f['fileNameOnDisk']}"] = (a, f)

    # Repart d'un dépôt propre (on garde .git, README et les fichiers web)
    for p in DEPOT.iterdir():
        if p.name in (".git", "README.md", "index.html", ".nojekyll", "LISEZMOI.md", "outils", "installation"):
            continue
        shutil.rmtree(p) if p.is_dir() else p.unlink()

    fichiers = []   # (chemin, hash, metafile, preserve)

    def ajouter_brut(rel, data, preserve=False):
        cible = DEPOT / rel
        cible.parent.mkdir(parents=True, exist_ok=True)
        cible.write_bytes(data)
        fichiers.append((rel, sha(data), False, preserve or any(re.search(p, rel) for p in PRESERVER)))

    # 1) Mods et packs CurseForge : simple fiche avec l'adresse officielle
    nb_cf = 0
    for rel, (a, f) in sorted(cf.items()):
        if f["fileNameOnDisk"] in IGNORER_CF:
            continue
        if not (SRC / rel).exists() and not (SRC / "liste" / rel).exists():
            # présent dans la liste CurseForge mais absent du disque (désactivé) : on l'ignore
            pass
        sha1 = next((h["value"] for h in f.get("hashes", []) if h["type"] == 1), None)
        url = f["downloadUrl"].rsplit("/", 1)
        url = url[0] + "/" + quote(unquote(url[1]), safe="")
        nom = re.sub(r"[^a-z0-9]+", "-", a["name"].lower()).strip("-") or str(a["addonID"])
        meta_rel = f"{rel.split('/')[0]}/{nom}.pw.toml"
        txt = (f"name = {toml_str(a['name'])}\nfilename = {toml_str(f['fileNameOnDisk'])}\nside = \"both\"\n\n"
               f"[download]\nurl = {toml_str(url)}\nhash-format = \"sha1\"\nhash = {toml_str(sha1)}\n\n"
               f"[update.curseforge]\nfile-id = {f['id']}\nproject-id = {a['addonID']}\n")
        data = txt.encode()
        (DEPOT / meta_rel).parent.mkdir(parents=True, exist_ok=True)
        (DEPOT / meta_rel).write_bytes(data)
        fichiers.append((meta_rel, sha(data), True, False))
        nb_cf += 1

    # 1b) Fiches écrites à la main (mods Modrinth) : source/metafichiers/<dossier>/*.pw.toml
    extra = SRC / "metafichiers"
    if extra.exists():
        for p in sorted(extra.rglob("*.pw.toml")):
            meta_rel = p.relative_to(extra).as_posix()
            data = p.read_bytes()
            (DEPOT / meta_rel).parent.mkdir(parents=True, exist_ok=True)
            (DEPOT / meta_rel).write_bytes(data)
            fichiers.append((meta_rel, sha(data), True, False))
            nb_cf += 1

    # 2) Tout le reste : fichiers Academy hébergés dans le dépôt
    nb_brut = 0
    for d in DOSSIERS:
        base = SRC / d
        if not base.exists():
            continue
        for p in sorted(base.rglob("*")):
            if not p.is_file():
                continue
            rel = p.relative_to(SRC).as_posix()
            if rel in cf or exclu(rel):
                continue
            data = p.read_bytes()
            if rel == "config/defaultoptions/options.txt" and (SRC / "options.txt").exists():
                data = options_par_defaut(data, (SRC / "options.txt").read_text(encoding="utf-8", errors="replace"))
            if len(data) > LIMITE and rel.endswith(".jar"):
                for r2, d2 in decouper_jar(rel, data):
                    ajouter_brut(r2, d2); nb_brut += 1
                continue
            if len(data) > LIMITE:
                raise SystemExit(f"Fichier trop gros pour GitHub : {rel} ({len(data)//1048576} Mo)")
            ajouter_brut(rel, data); nb_brut += 1

    if (SRC / "servers.dat").exists():
        ajouter_brut("servers.dat", (SRC / "servers.dat").read_bytes(), preserve=True)

    # 3) Fichier de version lu par Academy Pack Guard
    ajouter_brut("config/academy-pack/version.txt", (VERSION + "\n").encode())

    # 4) index.toml + pack.toml
    lignes = ['hash-format = "sha256"', ""]
    for rel, h, meta, pres in sorted(fichiers):
        lignes += ["[[files]]", f"file = {toml_str(rel)}", f"hash = {toml_str(h)}"]
        if meta: lignes.append("metafile = true")
        if pres: lignes.append("preserve = true")
        lignes.append("")
    index = "\n".join(lignes).encode()
    (DEPOT / "index.toml").write_bytes(index)
    pack = (f'name = "Cobblemon Academy"\nauthor = "Academy"\nversion = {toml_str(VERSION)}\n'
            f'pack-format = "packwiz:1.1.0"\n\n[index]\nfile = "index.toml"\nhash-format = "sha256"\n'
            f'hash = {toml_str(sha(index))}\n\n[versions]\nminecraft = "{MC}"\nfabric = "{FABRIC}"\n')
    (DEPOT / "pack.toml").write_text(pack)
    (DEPOT / ".nojekyll").write_text("")
    taille = sum((DEPOT / r).stat().st_size for r, *_ in fichiers)
    print(f"Version {VERSION} : {nb_cf} fichiers CurseForge, {nb_brut} fichiers Academy, {len(fichiers)} au total, "
          f"{taille/1e6:.0f} Mo hébergés")


def options_par_defaut(defaut, perso):
    """Reprend la liste des packs de ressources activés de l'instance de référence."""
    txt = defaut.decode("utf-8", errors="replace")
    for cle in ("resourcePacks", "incompatibleResourcePacks"):
        m = re.search(rf"(?m)^{cle}:.*$", perso)
        if not m:
            continue
        if re.search(rf"(?m)^{cle}:.*$", txt):
            txt = re.sub(rf"(?m)^{cle}:.*$", lambda _: m.group(0), txt)
        else:
            txt = txt.rstrip("\n") + "\n" + m.group(0) + "\n"
    # dossiers de packs livrés en .zip (des milliers de petits fichiers sinon)
    for d in DOSSIERS_EN_ZIP:
        txt = txt.replace(f'"file/{d}"', f'"file/{d}.zip"')
    return txt.encode("utf-8")


def decouper_jar(rel, data):
    """Sépare les musiques d'un jar trop gros dans un second mod « ressources seulement »."""
    zin = zipfile.ZipFile(io.BytesIO(data))
    principal, musiques = io.BytesIO(), []
    nom = Path(rel).stem
    with zipfile.ZipFile(principal, "w", zipfile.ZIP_DEFLATED) as zp:
        for e in zin.infolist():
            if e.filename.endswith(".ogg"):
                musiques.append(e)
            else:
                zp.writestr(e, zin.read(e))
    morceaux, courant, taille = [], [], 0
    for e in musiques:
        if taille + e.compress_size > 80 * 1024 * 1024 and courant:
            morceaux.append(courant); courant, taille = [], 0
        courant.append(e); taille += e.compress_size
    if courant: morceaux.append(courant)
    yield rel, principal.getvalue()
    for i, lot in enumerate(morceaux, 1):
        b = io.BytesIO()
        ident = re.sub(r"[^a-z0-9_]", "_", nom.lower())[:40] + f"_sons{i}"
        with zipfile.ZipFile(b, "w", zipfile.ZIP_STORED) as z:
            info = zipfile.ZipInfo("fabric.mod.json", date_time=(2026, 1, 1, 0, 0, 0))  # date fixe : fichier identique d'une version à l'autre
            z.writestr(info, json.dumps({
                "schemaVersion": 1, "id": ident, "version": "1.0.0", "name": f"{nom} (sons {i})",
                "description": "Sons de " + nom + " (séparés pour l'hébergement).", "environment": "*"}))
            for e in lot:
                z.writestr(e, zin.read(e))
        yield f"mods/{nom}-sons{i}.jar", b.getvalue()


if __name__ == "__main__":
    main()
