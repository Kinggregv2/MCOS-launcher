/*
 * ATLauncher - https://github.com/ATLauncher/ATLauncher
 * Copyright (C) 2013-2022 ATLauncher
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package com.atlauncher.easypacks;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.atlauncher.data.modrinth.ModrinthChannel;
import com.atlauncher.data.modrinth.ModrinthDependency;
import com.atlauncher.data.modrinth.ModrinthDependencyType;
import com.atlauncher.data.modrinth.ModrinthFile;
import com.atlauncher.data.modrinth.ModrinthVersion;
import com.atlauncher.data.modrinth.pack.ModrinthModpackFile;
import com.atlauncher.data.modrinth.pack.ModrinthModpackManifest;

/**
 * Works out which Minecraft versions each easy pack can run on, which pack to use for a version, and the exact mod
 * files to install.
 *
 * A pack supports a Minecraft version when every one of its required mods has a release for that version and the
 * pack's loader. The automatic choice is the newest such version across the category's packs; for any version, the
 * pack used is the compatible one with the best (lowest) priority number.
 */
public class EasyPackResolver {
    private final EasyPackSource source;
    private final Map<String, List<ModrinthVersion>> versionCache = new HashMap<>();

    public EasyPackResolver(EasyPackSource source) {
        this.source = source;
    }

    /** What the person gets: a pack, a Minecraft version, and the list of packs that were possible. */
    public static class Choice {
        public final String minecraftVersion;
        public final EasyPackList.EasyPack pack;

        public Choice(String minecraftVersion, EasyPackList.EasyPack pack) {
            this.minecraftVersion = minecraftVersion;
            this.pack = pack;
        }
    }

    static List<String> modrinthLoaders(String loader) {
        // Quilt runs Fabric mods too
        return "quilt".equals(loader) ? Arrays.asList("quilt", "fabric") : Collections.singletonList(loader);
    }

    private List<ModrinthVersion> versionsOf(String project, String loader) throws IOException {
        String key = project.toLowerCase() + "|" + loader;
        List<ModrinthVersion> cached = versionCache.get(key);
        if (cached != null) {
            return cached;
        }

        List<String> loaders = modrinthLoaders(loader);
        List<ModrinthVersion> versions = Optional.ofNullable(source.versions(project, loaders))
                .orElse(Collections.emptyList()).stream()
                .filter(v -> v.loaders != null && v.loaders.stream().anyMatch(loaders::contains))
                .filter(v -> v.gameVersions != null && v.files != null && !v.files.isEmpty())
                .sorted(NEWEST_FIRST)
                .collect(Collectors.toList());
        versionCache.put(key, versions);
        return versions;
    }

    private static final Comparator<ModrinthVersion> NEWEST_FIRST = Comparator
            .comparing((ModrinthVersion v) -> published(v)).reversed();

    private static Instant published(ModrinthVersion v) {
        try {
            return Instant.parse(v.datePublished);
        } catch (Exception e) {
            return Instant.EPOCH;
        }
    }

    private static boolean counts(ModrinthVersion v, boolean allowBeta) {
        return v.versionType == ModrinthChannel.RELEASE || (allowBeta && v.versionType == ModrinthChannel.BETA);
    }

    /**
     * @return the Minecraft versions every required mod of the pack has a release for
     */
    public Set<String> supportedVersions(EasyPackList.EasyPack pack) throws IOException {
        Set<String> supported = null;
        for (EasyPackList.EasyPackMod mod : pack.requiredMods()) {
            Set<String> forMod = new HashSet<>();
            for (ModrinthVersion v : versionsOf(mod.id, pack.getLoader())) {
                if (counts(v, mod.allowBeta)) {
                    forMod.addAll(v.gameVersions);
                }
            }
            if (supported == null) {
                supported = forMod;
            } else {
                supported.retainAll(forMod);
            }
            if (supported.isEmpty()) {
                break;
            }
        }
        return supported == null ? new HashSet<>() : supported;
    }

    /**
     * @param packs a category's packs, in priority order
     * @param minecraftVersions the Minecraft versions the launcher can install, newest first
     * @return for each Minecraft version that at least one pack supports (newest first), its packs in priority order
     */
    public LinkedHashMap<String, List<EasyPackList.EasyPack>> options(List<EasyPackList.EasyPack> packs,
            List<String> minecraftVersions) throws IOException {
        Map<EasyPackList.EasyPack, Set<String>> supported = new LinkedHashMap<>();
        for (EasyPackList.EasyPack pack : packs) {
            supported.put(pack, supportedVersions(pack));
        }

        LinkedHashMap<String, List<EasyPackList.EasyPack>> options = new LinkedHashMap<>();
        for (String minecraftVersion : minecraftVersions) {
            List<EasyPackList.EasyPack> forVersion = packs.stream()
                    .filter(p -> supported.get(p).contains(minecraftVersion))
                    .collect(Collectors.toList());
            if (!forVersion.isEmpty()) {
                options.put(minecraftVersion, forVersion);
            }
        }
        return options;
    }

    /**
     * @return the newest Minecraft version and the best pack for it, or null if no pack works on any version
     */
    public Choice automatic(LinkedHashMap<String, List<EasyPackList.EasyPack>> options) {
        return options.entrySet().stream().findFirst()
                .map(e -> new Choice(e.getKey(), e.getValue().get(0)))
                .orElse(null);
    }

    private Optional<ModrinthVersion> newestFor(String project, String loader, String minecraftVersion,
            boolean allowBeta) throws IOException {
        List<ModrinthVersion> forVersion = versionsOf(project, loader).stream()
                .filter(v -> v.gameVersions.contains(minecraftVersion))
                .collect(Collectors.toList());
        Optional<ModrinthVersion> release = forVersion.stream().filter(v -> counts(v, allowBeta)).findFirst();
        return release.isPresent() ? release : Optional.empty();
    }

    /**
     * @return the files to install for the pack on that Minecraft version, with the mods' required dependencies,
     *         as a Modrinth modpack manifest the instance installer understands
     */
    public ModrinthModpackManifest buildManifest(EasyPackList.EasyPack pack, String minecraftVersion)
            throws IOException, EasyPackException {
        String loader = pack.getLoader();
        Map<String, ModrinthVersion> chosen = new LinkedHashMap<>();

        for (EasyPackList.EasyPackMod mod : pack.mods) {
            Optional<ModrinthVersion> version = newestFor(mod.id, loader, minecraftVersion, mod.allowBeta);
            if (!version.isPresent()) {
                if (mod.optional) {
                    continue;
                }
                throw new EasyPackException(String.format("%s has no release for Minecraft %s.",
                        mod.name == null ? mod.id : mod.name, minecraftVersion));
            }
            chosen.putIfAbsent(version.get().projectId, version.get());
        }

        addDependencies(chosen, loader, minecraftVersion);

        String loaderVersion = source.loaderVersion(loader, minecraftVersion);
        if (loaderVersion == null) {
            throw new EasyPackException(String.format("There's no %s loader for Minecraft %s yet.",
                    "quilt".equals(loader) ? "Quilt" : "Fabric", minecraftVersion));
        }

        ModrinthModpackManifest manifest = new ModrinthModpackManifest();
        manifest.formatVersion = 1;
        manifest.game = "minecraft";
        manifest.name = pack.name == null ? pack.id : pack.name;
        manifest.summary = pack.description;
        manifest.versionId = minecraftVersion;
        manifest.dependencies = new LinkedHashMap<>();
        manifest.dependencies.put("minecraft", minecraftVersion);
        manifest.dependencies.put("quilt".equals(loader) ? "quilt-loader" : "fabric-loader", loaderVersion);
        manifest.files = new ArrayList<>();

        for (ModrinthVersion version : chosen.values()) {
            ModrinthFile file = version.getPrimaryFile();
            ModrinthModpackFile packFile = new ModrinthModpackFile();
            packFile.path = "mods/" + file.filename;
            packFile.hashes = new HashMap<>();
            if (file.hashes != null) {
                packFile.hashes.putAll(file.hashes);
            }
            packFile.downloads = Collections.singletonList(file.url);
            packFile.fileSize = file.size;
            manifest.files.add(packFile);
        }

        return manifest;
    }

    private void addDependencies(Map<String, ModrinthVersion> chosen, String loader, String minecraftVersion)
            throws IOException, EasyPackException {
        Set<String> checked = new LinkedHashSet<>();
        boolean added = true;
        while (added) {
            added = false;
            for (ModrinthVersion version : new ArrayList<>(chosen.values())) {
                if (!checked.add(version.id) || version.dependencies == null) {
                    continue;
                }
                for (ModrinthDependency dependency : version.dependencies) {
                    if (dependency.dependencyType != ModrinthDependencyType.REQUIRED
                            || (dependency.projectId != null && chosen.containsKey(dependency.projectId))) {
                        continue;
                    }

                    ModrinthVersion found = null;
                    if (dependency.projectId != null && dependency.versionId == null
                            && versionsOf(dependency.projectId, loader).isEmpty()) {
                        // some mods list a dependency that only exists for another loader (for example a Forge
                        // library on their Fabric version); it can't be installed here and isn't needed
                        continue;
                    }
                    if (dependency.projectId != null) {
                        // newest release, or a beta if the dependency has no release for this version
                        found = newestFor(dependency.projectId, loader, minecraftVersion, false)
                                .orElse(newestFor(dependency.projectId, loader, minecraftVersion, true)
                                        .orElse(null));
                    }
                    if (found == null && dependency.versionId != null) {
                        found = source.version(dependency.versionId);
                    }
                    if (found == null || found.files == null || found.files.isEmpty()) {
                        throw new EasyPackException(String.format(
                                "A mod in this pack needs another mod (%s) that has no version for Minecraft %s.",
                                dependency.projectId == null ? dependency.versionId : dependency.projectId,
                                minecraftVersion));
                    }
                    if (!chosen.containsKey(found.projectId)) {
                        chosen.put(found.projectId, found);
                        added = true;
                    }
                }
            }
        }
    }
}
