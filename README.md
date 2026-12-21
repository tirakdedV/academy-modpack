# Cobblemon Academy — installation du modpack

Modpack officiel du serveur **Cobblemon Academy 2.0** (Minecraft 1.21.1, Fabric).
Les mises à jour s'installent toutes seules à chaque lancement du jeu.

## Installer (une seule fois)

1. **Prism Launcher** : télécharge l'installeur Windows sur https://prismlauncher.org/download/windows/ et installe-le
   (laisse « Visual Studio Runtime » coché).
2. Ouvre Prism, choisis le français, puis en haut à droite **Comptes → Gérer les comptes → Ajouter Microsoft**
   et connecte-toi avec le compte qui possède Minecraft.
3. Télécharge l'instance : **[Cobblemon-Academy-Prism.zip](https://github.com/tirakdedV/academy-modpack/raw/main/installation/Cobblemon-Academy-Prism.zip)**
   (ne la décompresse pas).
4. Dans Prism : **Ajouter une instance → Importer → Parcourir**, choisis le fichier téléchargé, puis **OK**
   (ou glisse simplement le fichier dans la fenêtre de Prism).
5. Double-clique sur l'instance. Au premier lancement, une fenêtre télécharge le modpack (environ 1,2 Go), puis le jeu démarre.

**Musiques (facultatif)** : récupère le pack « Pokemusic » sur le Discord du serveur et extrais-le dans le dossier
`resourcepacks` de l'instance (clic droit sur l'instance → Dossier → `.minecraft` → `resourcepacks`).

## Mises à jour

Rien à faire : quand le serveur annonce une mise à jour, quitte le jeu et relance l'instance depuis Prism.

---

Technique : adresse du pack `https://raw.githubusercontent.com/tirakdedV/academy-modpack/main/pack.toml`.
Les mods publiés sur CurseForge sont téléchargés depuis CurseForge ; les mods et packs propres à Academy sont hébergés ici.
`outils/` contient le générateur du pack et les sources du mod **Academy Pack Guard**.

## Crédits

- Shaders : **Complementary Reimagined** par EminGT (https://www.complementary.dev/) avec **Euphoria Patches** par SpacEagle17,
  générés par le mod Euphoria Patcher inclus dans le pack.
