# MC OS launcher Linux packages

Every package installs the MC OS launcher together with an unmodified Prism Launcher, which only starts
the game (so its Microsoft sign-in works) and never shows up in the menus. The release workflow
(`.github/workflows/mcos.yml`) builds them all; a `v*` tag publishes them.

| Distro | File | Install | Prism |
|---|---|---|---|
| Fedora (and MC OS) | `mcos-launcher-VERSION-1.x86_64.rpm` | `sudo dnf install ./FILE` | inside the package |
| Debian, Ubuntu, Mint | `mcos-launcher_VERSION_amd64.deb` | `sudo apt install ./FILE` | inside the package |
| Arch | `mcos-launcher-VERSION-1-any.pkg.tar.zst` | `sudo pacman -U FILE` | Arch's `prismlauncher`, installed with it |
| Any | `MCOS-Launcher-VERSION-x86_64.AppImage` | `chmod +x FILE` and run it | inside, with Java |
| Any | `MCOS-Launcher-VERSION-x86_64.flatpak` | `flatpak install --user FILE` | built from source inside |

If a distro's own `prismlauncher` is installed, the .rpm, .deb and AppImage use it instead of their own copy.
The bundled Prism version is set in `prism.env` (and in the Flatpak manifest).
