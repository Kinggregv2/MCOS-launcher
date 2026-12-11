# Built by .github/workflows/mcos.yml: rpmbuild -bb --define "mcosversion X" --define "jar PATH" --define "srcdir DIR"
Name:           mcos-launcher
Version:        %{mcosversion}
Release:        1
Summary:        MC OS Minecraft launcher (talks only to Modrinth, Microsoft, Mojang and mod loaders)
License:        GPL-3.0-or-later
URL:            https://github.com/Kinggregv2/MCOS-launcher
BuildArch:      noarch
Requires:       java >= 1:17
Requires:       xrandr

%description
A Minecraft launcher for MC OS, forked from ATLauncher. It installs Minecraft, Fabric, Quilt,
Forge and NeoForge, and modpacks from Modrinth. It connects only to Modrinth, Microsoft (sign-in),
Mojang (the game) and the mod loaders' own servers.

%install
install -Dm0644 %{jar} %{buildroot}/usr/share/mcos-launcher/mcos-launcher.jar
install -Dm0755 %{srcdir}/mcos-launcher %{buildroot}/usr/bin/mcos-launcher
install -Dm0644 %{srcdir}/mcos-launcher.desktop %{buildroot}/usr/share/applications/mcos-launcher.desktop
install -Dm0644 %{srcdir}/mcos-launcher.png %{buildroot}/usr/share/pixmaps/mcos-launcher.png

%files
/usr/bin/mcos-launcher
/usr/share/mcos-launcher/mcos-launcher.jar
/usr/share/applications/mcos-launcher.desktop
/usr/share/pixmaps/mcos-launcher.png
