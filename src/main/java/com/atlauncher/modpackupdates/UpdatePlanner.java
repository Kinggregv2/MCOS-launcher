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
package com.atlauncher.modpackupdates;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

/**
 * Works out how a modpack can be updated: to the newest Minecraft release that every mod, resource pack and shader
 * pack in it is available for on Modrinth, or else to newer versions of its files for the Minecraft version it's on.
 */
public class UpdatePlanner {
    /** How many newer Minecraft releases to try, newest first. */
    private static final int MAX_NEWER_RELEASES = 8;

    private final UpdateSource source;
    private final Predicate<String> canInstall;
    /** MC OS: Multi Keybinds builds to keep in every instance, or null to leave them alone. */
    private KeybindBuilds keybinds;
    /** MC OS: the builds.json of each MC OS mod repository ("MCOperatingSystem/NAME"), or null to leave them alone. */
    private java.util.function.Function<String, KeybindBuilds> mcosBuilds;
    /** Quilted Fabric API stands in for Fabric API on Quilt. */
    private static final String FABRIC_API = "P7dR8mSH";
    private static final String QUILTED_FABRIC_API = "qvIfYCYJ";

    public UpdatePlanner(UpdateSource source) {
        this(source, version -> true);
    }

    /**
     * @param canInstall if the launcher can install a Minecraft version (newer ones can take a while to show up)
     */
    public UpdatePlanner(UpdateSource source, Predicate<String> canInstall) {
        this.source = source;
        this.canInstall = canInstall;
    }

    /**
     * @return the Minecraft versions the launcher in this working directory can install, from its saved list
     */
    public static Predicate<String> installableIn(Path workingDir) {
        Set<String> versions = new HashSet<>();
        Path file = workingDir.resolve("configs").resolve("json").resolve("minecraft_versions.json");
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            for (JsonElement version : JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("versions")) {
                versions.add(version.getAsJsonObject().get("id").getAsString());
            }
        } catch (Exception e) {
            // no list yet: nothing can be installed
        }
        return versions::contains;
    }

    public UpdatePlanner withKeybinds(KeybindBuilds keybinds) {
        this.keybinds = keybinds;
        return this;
    }

    /**
     * MC OS mods (installed from github.com/MCOperatingSystem) come from their own releases, not Modrinth: each is
     * swapped for the jar its builds.json lists for the new Minecraft version, and a version without a build for
     * every one of them is skipped, so a mod is never left on a build for another version.
     */
    public UpdatePlanner withMcosMods(java.util.function.Function<String, KeybindBuilds> buildsForRepo) {
        this.mcosBuilds = buildsForRepo;
        return this;
    }

    public UpdatePlan plan(InstanceSnapshot instance) throws IOException {
        return plan(instance, true);
    }

    /**
     * @return the plan for newer files for the Minecraft version the instance is on (no move to a newer one)
     */
    public UpdatePlan planForCurrentVersion(InstanceSnapshot instance) throws IOException {
        return plan(instance, false);
    }

    private UpdatePlan plan(InstanceSnapshot instance, boolean allowNewMinecraft) throws IOException {
        UpdatePlan plan = new UpdatePlan(instance.name, instance.dir, instance.minecraftVersion);
        boolean useKeybinds = useKeybinds(instance);

        // group the files by the Modrinth loaders their type uses
        Map<List<String>, List<ContentItem>> groups = new LinkedHashMap<>();
        List<ContentItem> keybindItems = new ArrayList<>();
        Map<String, List<ContentItem>> mcosItems = new LinkedHashMap<>();
        for (ContentItem item : instance.items) {
            if (useKeybinds && "mods".equals(item.type) && KeybindBuilds.modOf(item.file) != null) {
                // not on Modrinth: these come from their own releases
                keybindItems.add(item);
                continue;
            }
            if (item.mcosRepo != null && "mods".equals(item.type)) {
                if (mcosBuilds == null) {
                    plan.blockers.add(item.file + " (an MC OS mod; the launcher's update button leaves it alone)");
                } else {
                    mcosItems.computeIfAbsent(item.mcosRepo, k -> new ArrayList<>()).add(item);
                }
                continue;
            }
            List<String> loaders = loadersFor(item.type, instance.loaderType);
            if (loaders == null) {
                plan.blockers.add(item.file + " (" + item.type + " files can't be updated automatically)");
            } else if (item.sha1 == null) {
                plan.blockers.add(item.file + " (file is missing)");
            } else {
                groups.computeIfAbsent(loaders, k -> new ArrayList<>()).add(item);
            }
        }

        Map<String, KeybindBuilds> mcosBuildsByRepo = new LinkedHashMap<>();
        for (String repo : mcosItems.keySet()) {
            KeybindBuilds builds = mcosBuilds.apply(repo);
            mcosBuildsByRepo.put(repo, builds == null ? new KeybindBuilds(new ArrayList<>()) : builds);
        }
        List<String> modLoaders = instance.loaderType == null ? null : loadersFor("mods", instance.loaderType);

        // moving to a newer Minecraft version needs the loader to be installable again for it
        boolean canChangeMinecraft = plan.blockers.isEmpty() && instance.vanilla
                && (instance.loaderType == null || "fabric".equals(instance.loaderType));
        if (!canChangeMinecraft && plan.blockers.isEmpty()) {
            plan.blockers.add(instance.vanilla
                    ? instance.loaderType + " modpacks can only get file updates, not new Minecraft versions"
                    : "downloaded modpacks get new Minecraft versions from their own updates");
        }

        if (canChangeMinecraft && allowNewMinecraft) {
            for (String candidate : newerReleases(instance.minecraftVersion)) {
                if (!canInstall.test(candidate)) {
                    continue;
                }
                if ("fabric".equals(instance.loaderType) && !source.fabricSupports(candidate)) {
                    continue;
                }
                if (useKeybinds && keybinds.find(candidate, loadersFor("mods", instance.loaderType)) == null) {
                    // every MC OS instance keeps Multi Keybinds: wait until it's built for that version
                    continue;
                }
                if (!mcosBuildsByRepo.isEmpty() && (modLoaders == null || mcosBuildsByRepo.values().stream()
                        .anyMatch(b -> b.find(candidate, modLoaders) == null))) {
                    // an MC OS mod has no build for that version yet
                    continue;
                }

                Map<String, ModrinthFileVersion> found = lookup(groups, candidate);
                if (found.size() == countItems(groups)) {
                    plan.targetMinecraftVersion = candidate;
                    for (List<ContentItem> items : groups.values()) {
                        for (ContentItem item : items) {
                            ModrinthFileVersion version = found.get(item.sha1);
                            // files that already work on the new version are kept as they are
                            if (!item.sha1.equalsIgnoreCase(version.sha1)) {
                                plan.updates.add(new UpdatePlan.FileUpdate(item, version));
                            }
                        }
                    }
                    finish(plan, instance, found, keybindItems, mcosItems, mcosBuildsByRepo);
                    return plan;
                }
            }
        }

        // no newer Minecraft version works for everything: just update files for the current one
        Map<String, ModrinthFileVersion> found = lookup(groups, instance.minecraftVersion);
        for (List<ContentItem> items : groups.values()) {
            for (ContentItem item : items) {
                ModrinthFileVersion version = found.get(item.sha1);
                if (version != null && !item.sha1.equalsIgnoreCase(version.sha1)) {
                    plan.updates.add(new UpdatePlan.FileUpdate(item, version));
                }
            }
        }

        finish(plan, instance, found, keybindItems, mcosItems, mcosBuildsByRepo);
        return plan;
    }

    private boolean useKeybinds(InstanceSnapshot instance) {
        return keybinds != null && !keybinds.isEmpty() && instance.loaderType != null
                && loadersFor("mods", instance.loaderType) != null;
    }

    /**
     * Adds Multi Keybinds (new or updated) and the Modrinth mods that new files need.
     */
    private void finish(UpdatePlan plan, InstanceSnapshot instance, Map<String, ModrinthFileVersion> found,
            List<ContentItem> keybindItems, Map<String, List<ContentItem>> mcosItems,
            Map<String, KeybindBuilds> mcosBuildsByRepo) throws IOException {
        List<String> modLoaders = instance.loaderType == null ? null : loadersFor("mods", instance.loaderType);
        Set<String> mcosRequired = new java.util.LinkedHashSet<>();
        if (modLoaders != null) {
            for (Map.Entry<String, List<ContentItem>> entry : mcosItems.entrySet()) {
                KeybindBuilds.Build build = mcosBuildsByRepo.get(entry.getKey()).find(plan.targetMinecraftVersion,
                        modLoaders);
                if (build == null) {
                    plan.blockers.add(entry.getKey() + " has no build for Minecraft " + plan.targetMinecraftVersion
                            + " yet");
                } else if (swapMcosFiles(plan, entry.getKey(), entry.getValue(), build)) {
                    mcosRequired.addAll(build.modrinthRequires);
                }
            }
        }
        if (modLoaders == null || keybinds == null) {
            // (only the Minecraft updater adds mods; the launcher's own update button just swaps files)
            return;
        }
        String minecraftVersion = plan.targetMinecraftVersion;

        Set<String> present = new HashSet<>();
        for (ModrinthFileVersion version : found.values()) {
            present.add(version.projectId);
        }
        Set<String> required = new java.util.LinkedHashSet<>(mcosRequired);
        for (UpdatePlan.FileUpdate update : plan.updates) {
            required.addAll(update.version.requiredProjects);
        }

        if (useKeybinds(instance)) {
            KeybindBuilds.Build build = keybinds.find(minecraftVersion, modLoaders);
            if (build != null) {
                for (ModrinthFileVersion file : build.files) {
                    String mod = KeybindBuilds.modOf(file.fileName);
                    ContentItem existing = null;
                    for (ContentItem item : keybindItems) {
                        if (mod != null && mod.equals(KeybindBuilds.modOf(item.file))) {
                            existing = item;
                            break;
                        }
                    }
                    if (existing == null) {
                        plan.additions.add(file);
                        required.addAll(build.modrinthRequires);
                    } else if (!existing.file.equals(file.fileName)) {
                        plan.updates.add(new UpdatePlan.FileUpdate(existing, file));
                        required.addAll(build.modrinthRequires);
                    }
                }
                if (!plan.updates.isEmpty() || !plan.additions.isEmpty()) {
                    // the keybind mods' own needs (Fabric API) must be there whatever changed
                    required.addAll(build.modrinthRequires);
                }
            }
        }

        if (present.contains(QUILTED_FABRIC_API)) {
            present.add(FABRIC_API);
        }

        // the mods new files need, and what those need in turn
        java.util.Deque<String> todo = new java.util.ArrayDeque<>(required);
        int lookups = 0;
        while (!todo.isEmpty() && lookups < 20) {
            String projectId = todo.poll();
            if (present.contains(projectId)) {
                continue;
            }
            lookups++;
            ModrinthFileVersion version = source.newestProjectVersion(projectId, modLoaders, minecraftVersion);
            present.add(projectId);
            if (version == null) {
                plan.blockers.add("a needed mod (Modrinth project " + projectId + ") has no version for Minecraft "
                        + minecraftVersion);
                continue;
            }
            plan.additions.add(version);
            todo.addAll(version.requiredProjects);
        }
    }

    /**
     * Puts the build's jars in place of the mod's installed ones: each old jar is paired with the new jar of the
     * same name (NAME of NAME-VERSION+MINECRAFT-LOADER.jar), the rest in order; new jars left over are added.
     *
     * @return if anything changes
     */
    private static boolean swapMcosFiles(UpdatePlan plan, String repo, List<ContentItem> items,
            KeybindBuilds.Build build) {
        List<ContentItem> oldItems = new ArrayList<>(items);
        List<ModrinthFileVersion> newFiles = new ArrayList<>();
        for (ModrinthFileVersion file : build.files) {
            file.mcosRepo = repo;
            ContentItem same = null;
            for (ContentItem item : oldItems) {
                if (item.file.equals(file.fileName)) {
                    same = item;
                }
            }
            if (same != null) {
                oldItems.remove(same); // already the right jar
            } else {
                newFiles.add(file);
            }
        }
        boolean changed = false;
        for (ModrinthFileVersion file : new ArrayList<>(newFiles)) {
            String base = KeybindBuilds.jarBaseName(file.fileName);
            for (ContentItem item : oldItems) {
                if (base != null && base.equals(KeybindBuilds.jarBaseName(item.file))) {
                    plan.updates.add(new UpdatePlan.FileUpdate(item, file));
                    oldItems.remove(item);
                    newFiles.remove(file);
                    changed = true;
                    break;
                }
            }
        }
        for (ModrinthFileVersion file : newFiles) {
            if (!oldItems.isEmpty()) {
                plan.updates.add(new UpdatePlan.FileUpdate(oldItems.remove(0), file));
            } else {
                plan.additions.add(file);
            }
            changed = true;
        }
        return changed;
    }

    private List<String> newerReleases(String current) throws IOException {
        List<String> releases = source.releasesNewestFirst();
        int index = releases.indexOf(current);
        if (index <= 0) {
            // already the newest, or not a release (snapshot), so don't guess
            return Collections.emptyList();
        }
        return releases.subList(0, Math.min(index, MAX_NEWER_RELEASES));
    }

    private Map<String, ModrinthFileVersion> lookup(Map<List<String>, List<ContentItem>> groups, String minecraftVersion)
            throws IOException {
        Map<String, ModrinthFileVersion> found = new HashMap<>();
        for (Map.Entry<List<String>, List<ContentItem>> group : groups.entrySet()) {
            List<String> sha1s = new ArrayList<>();
            for (ContentItem item : group.getValue()) {
                sha1s.add(item.sha1);
            }
            found.putAll(source.latestVersions(sha1s, group.getKey(), minecraftVersion));
        }
        return found;
    }

    private static int countItems(Map<List<String>, List<ContentItem>> groups) {
        // lookups are by hash, so the same file twice counts once
        java.util.Set<String> hashes = new java.util.HashSet<>();
        for (List<ContentItem> items : groups.values()) {
            for (ContentItem item : items) {
                hashes.add(item.sha1.toLowerCase(Locale.ENGLISH));
            }
        }
        return hashes.size();
    }

    /**
     * @return the Modrinth loaders to look a file up with, or null if that kind of file can't be updated
     */
    static List<String> loadersFor(String type, String loaderType) {
        switch (type.toLowerCase(Locale.ENGLISH)) {
            case "mods":
                if (loaderType == null) {
                    return null;
                }
                switch (loaderType) {
                    case "fabric":
                        return Collections.singletonList("fabric");
                    case "quilt":
                        return Arrays.asList("quilt", "fabric");
                    case "forge":
                        return Collections.singletonList("forge");
                    case "neoforge":
                        return Collections.singletonList("neoforge");
                    default:
                        return null;
                }
            case "resourcepack":
                return Collections.singletonList("minecraft");
            case "shaderpack":
                return Arrays.asList("iris", "optifine", "canvas", "vanilla");
            default:
                return null;
        }
    }
}
