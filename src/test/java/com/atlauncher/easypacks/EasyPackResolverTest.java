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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.atlauncher.data.modrinth.ModrinthChannel;
import com.atlauncher.data.modrinth.ModrinthDependency;
import com.atlauncher.data.modrinth.ModrinthDependencyType;
import com.atlauncher.data.modrinth.ModrinthFile;
import com.atlauncher.data.modrinth.ModrinthVersion;
import com.atlauncher.data.modrinth.pack.ModrinthModpackFile;
import com.atlauncher.data.modrinth.pack.ModrinthModpackManifest;
import com.google.gson.Gson;

public class EasyPackResolverTest {
    private static final List<String> MINECRAFT = Arrays.asList("26.4", "26.3", "26.2", "26.1", "1.21.11");

    static class FakeSource implements EasyPackSource {
        final Map<String, List<ModrinthVersion>> versions = new HashMap<>();
        final Map<String, ModrinthVersion> byId = new HashMap<>();
        int calls = 0;

        ModrinthVersion add(String project, String id, ModrinthChannel channel, String date, String... games) {
            ModrinthVersion v = new ModrinthVersion();
            v.id = id;
            v.projectId = project;
            v.versionType = channel;
            v.datePublished = date;
            v.gameVersions = Arrays.asList(games);
            v.loaders = Collections.singletonList("fabric");
            ModrinthFile file = new ModrinthFile();
            file.filename = project + "-" + id + ".jar";
            file.url = "https://cdn.modrinth.com/data/" + project + "/" + file.filename;
            file.primary = true;
            file.size = 100L;
            file.hashes = new HashMap<>();
            file.hashes.put("sha1", "sha1-" + id);
            file.hashes.put("sha512", "sha512-" + id);
            v.files = Collections.singletonList(file);
            v.dependencies = new ArrayList<>();
            versions.computeIfAbsent(project, k -> new ArrayList<>()).add(v);
            byId.put(id, v);
            return v;
        }

        @Override
        public List<ModrinthVersion> versions(String project, List<String> loaders) {
            calls++;
            return versions.getOrDefault(project, Collections.emptyList());
        }

        @Override
        public ModrinthVersion version(String versionId) {
            return byId.get(versionId);
        }

        @Override
        public String loaderVersion(String loader, String minecraftVersion) {
            return "0.17.0";
        }
    }

    private static EasyPackList.EasyPack pack(String id, int priority, String... mods) {
        EasyPackList.EasyPack pack = new EasyPackList.EasyPack();
        pack.id = id;
        pack.name = id;
        pack.category = "building";
        pack.priority = priority;
        for (String modId : mods) {
            EasyPackList.EasyPackMod mod = new EasyPackList.EasyPackMod();
            mod.optional = modId.startsWith("?");
            mod.id = modId.replace("?", "");
            pack.mods.add(mod);
        }
        return pack;
    }

    private static ModrinthDependency requires(String project) {
        ModrinthDependency dependency = new ModrinthDependency();
        dependency.projectId = project;
        dependency.dependencyType = ModrinthDependencyType.REQUIRED;
        return dependency;
    }

    @Test
    public void picksNewestVersionEveryRequiredModHasAReleaseFor() throws Exception {
        FakeSource source = new FakeSource();
        source.add("a", "a1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.1", "26.2", "26.3");
        source.add("a", "a2", ModrinthChannel.BETA, "2026-02-01T00:00:00Z", "26.4");
        source.add("b", "b1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.2", "26.3", "26.4");

        EasyPackResolver resolver = new EasyPackResolver(source);
        LinkedHashMap<String, List<EasyPackList.EasyPack>> options = resolver
                .options(Collections.singletonList(pack("p", 1, "a", "b")), MINECRAFT);

        // a only has a beta for 26.4, b has nothing for 26.1
        assertEquals(Arrays.asList("26.3", "26.2"), new ArrayList<>(options.keySet()));
        assertEquals("26.3", resolver.automatic(options).minecraftVersion);
    }

    @Test
    public void optionalModsDontHoldThePackBack() throws Exception {
        FakeSource source = new FakeSource();
        source.add("a", "a1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.3", "26.4");
        source.add("opt", "o1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.3");

        EasyPackResolver resolver = new EasyPackResolver(source);
        EasyPackList.EasyPack p = pack("p", 1, "a", "?opt");
        assertEquals("26.4", resolver.automatic(resolver.options(Collections.singletonList(p), MINECRAFT))
                .minecraftVersion);

        // left out on 26.4, installed on 26.3
        assertEquals(1, resolver.buildManifest(p, "26.4").files.size());
        assertEquals(2, resolver.buildManifest(p, "26.3").files.size());
    }

    @Test
    public void choosesByPriorityAmongPacksForTheVersion() throws Exception {
        FakeSource source = new FakeSource();
        // "old" was discontinued after 26.2, "new" replaces it
        source.add("old", "old1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.1", "26.2");
        source.add("new", "new1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.2", "26.3", "26.4");
        source.add("common", "c1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.1", "26.2", "26.3",
                "26.4");

        EasyPackList.EasyPack original = pack("original", 1, "old", "common");
        EasyPackList.EasyPack substitute = pack("substitute", 2, "new", "common");

        EasyPackResolver resolver = new EasyPackResolver(source);
        LinkedHashMap<String, List<EasyPackList.EasyPack>> options = resolver
                .options(Arrays.asList(original, substitute), MINECRAFT);

        EasyPackResolver.Choice auto = resolver.automatic(options);
        assertEquals("26.4", auto.minecraftVersion);
        assertEquals("substitute", auto.pack.id);

        // both work on 26.2: priority 1 wins
        assertEquals("original", options.get("26.2").get(0).id);
        assertEquals("original", options.get("26.1").get(0).id);
        assertEquals(1, options.get("26.1").size());
    }

    @Test
    public void nothingWhenNoVersionWorks() throws Exception {
        FakeSource source = new FakeSource();
        source.add("a", "a1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.4");
        source.add("b", "b1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.3");

        EasyPackResolver resolver = new EasyPackResolver(source);
        assertNull(resolver.automatic(
                resolver.options(Collections.singletonList(pack("p", 1, "a", "b", "missing")), MINECRAFT)));
    }

    @Test
    public void manifestHasNewestReleaseAndDependenciesOnce() throws Exception {
        FakeSource source = new FakeSource();
        source.add("a", "a-old", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.4");
        ModrinthVersion aNew = source.add("a", "a-new", ModrinthChannel.RELEASE, "2026-03-01T00:00:00Z", "26.4");
        source.add("a", "a-beta", ModrinthChannel.BETA, "2026-04-01T00:00:00Z", "26.4");
        ModrinthVersion b = source.add("b", "b1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.4");
        source.add("lib", "lib1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.4");
        source.add("api", "api1", ModrinthChannel.BETA, "2026-01-01T00:00:00Z", "26.4");
        aNew.dependencies.add(requires("lib"));
        b.dependencies.add(requires("lib"));
        source.byId.get("lib1").dependencies.add(requires("api"));

        ModrinthModpackManifest manifest = new EasyPackResolver(source).buildManifest(pack("p", 1, "a", "b"), "26.4");

        List<String> paths = manifest.files.stream().map(f -> f.path).collect(Collectors.toList());
        assertEquals(Arrays.asList("mods/a-a-new.jar", "mods/b-b1.jar", "mods/lib-lib1.jar", "mods/api-api1.jar"),
                paths);
        ModrinthModpackFile first = manifest.files.get(0);
        assertEquals("sha1-a-new", first.hashes.get("sha1"));
        assertEquals("26.4", manifest.dependencies.get("minecraft"));
        assertEquals("0.17.0", manifest.dependencies.get("fabric-loader"));
        assertEquals("minecraft", manifest.game);
    }

    @Test
    public void missingDependencyStopsThePack() throws Exception {
        FakeSource source = new FakeSource();
        source.add("a", "a1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.4").dependencies
                .add(requires("lib"));
        source.add("lib", "lib1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.3");

        assertThrows(EasyPackException.class,
                () -> new EasyPackResolver(source).buildManifest(pack("p", 1, "a"), "26.4"));
    }

    @Test
    public void skipsDependenciesThatDontExistForTheLoader() throws Exception {
        FakeSource source = new FakeSource();
        // e.g. a Forge-only library listed on a Fabric version by mistake
        source.add("a", "a1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.4").dependencies
                .add(requires("forge-only"));

        assertEquals(1, new EasyPackResolver(source).buildManifest(pack("p", 1, "a"), "26.4").files.size());
    }

    @Test
    public void asksModrinthOncePerMod() throws Exception {
        FakeSource source = new FakeSource();
        source.add("a", "a1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.4");
        EasyPackResolver resolver = new EasyPackResolver(source);
        resolver.options(Arrays.asList(pack("p", 1, "a"), pack("q", 2, "a")), MINECRAFT);
        resolver.buildManifest(pack("p", 1, "a"), "26.4");
        assertEquals(1, source.calls);
    }

    @Test
    public void defaultModsCountForEveryPack() throws Exception {
        FakeSource source = new FakeSource();
        source.add("a", "a1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.3", "26.4");
        source.add("base", "base1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.3");
        source.add("lib", "lib1", ModrinthChannel.RELEASE, "2026-01-01T00:00:00Z", "26.4");

        EasyPackList list = new EasyPackList();
        EasyPackList.Category category = new EasyPackList.Category();
        category.id = "building";
        list.categories.add(category);
        list.packs.add(pack("p", 1, "a"));
        list.defaults.add(pack("d", 1, "base", "?lib").mods.get(0));
        list.defaults.add(pack("d", 1, "base", "?lib").mods.get(1));
        assertTrue(list.problems().isEmpty(), String.join("; ", list.problems()));

        EasyPackResolver resolver = new EasyPackResolver(source);
        List<EasyPackList.EasyPack> packs = list.packsIn("building");
        assertEquals(3, packs.get(0).mods.size());
        // the required default holds the pack at 26.3; the original pack is left as it was
        assertEquals("26.3", resolver.automatic(resolver.options(packs, MINECRAFT)).minecraftVersion);
        assertEquals(1, list.packs.get(0).mods.size());
    }

    @Test
    public void builtInListIsValid() throws Exception {
        try (InputStreamReader reader = new InputStreamReader(
                EasyPackResolverTest.class.getResourceAsStream("/easy-packs/packs.json"), StandardCharsets.UTF_8)) {
            EasyPackList list = new Gson().fromJson(reader, EasyPackList.class);
            assertTrue(list.problems().isEmpty(), String.join("; ", list.problems()));
            for (EasyPackList.Category category : list.categories) {
                assertTrue(!list.packsIn(category.id).isEmpty(), category.id + " has no packs");
            }
        }
    }
}
