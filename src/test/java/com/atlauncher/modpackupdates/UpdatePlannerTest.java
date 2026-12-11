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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

public class UpdatePlannerTest {
    /** Fake Modrinth: which Minecraft versions each mod (by current hash) has a version for. */
    private static class FakeSource implements UpdateSource {
        final Map<String, List<String>> availability = new HashMap<>();
        final List<String> fabricVersions = new ArrayList<>(Arrays.asList("1.21.11", "1.21.12", "26.1"));

        @Override
        public List<String> releasesNewestFirst() {
            return Arrays.asList("26.1", "1.21.12", "1.21.11", "1.21.10");
        }

        @Override
        public Map<String, ModrinthFileVersion> latestVersions(List<String> sha1s, List<String> loaders,
                String minecraftVersion) {
            Map<String, ModrinthFileVersion> result = new HashMap<>();
            for (String sha1 : sha1s) {
                if (availability.getOrDefault(sha1, new ArrayList<>()).contains(minecraftVersion)) {
                    // the version for the current Minecraft version is the file itself
                    String newSha1 = minecraftVersion.equals("1.21.11") ? sha1 : sha1 + "-" + minecraftVersion;
                    result.put(sha1, new ModrinthFileVersion("v", "p", minecraftVersion, sha1 + ".jar",
                            "https://cdn.modrinth.com/" + sha1, newSha1));
                }
            }
            return result;
        }

        @Override
        public boolean fabricSupports(String minecraftVersion) {
            return fabricVersions.contains(minecraftVersion);
        }
    }

    private static InstanceSnapshot fabricPack(String... hashes) {
        List<ContentItem> items = new ArrayList<>();
        for (String hash : hashes) {
            items.add(new ContentItem(hash.startsWith("rp") ? "resourcepack" : "mods", hash + ".jar", false,
                    Paths.get(hash + ".jar"), hash));
        }
        return new InstanceSnapshot(Paths.get("pack"), "Pack", "1.21.11", "fabric", true, true, items);
    }

    @Test
    public void movesToNewestVersionEveryModSupports() throws Exception {
        FakeSource source = new FakeSource();
        source.availability.put("fabricapi", Arrays.asList("1.21.11", "1.21.12", "26.1"));
        source.availability.put("sodium", Arrays.asList("1.21.11", "1.21.12", "26.1"));
        source.availability.put("freecam", Arrays.asList("1.21.11", "1.21.12"));

        UpdatePlan plan = new UpdatePlanner(source).plan(fabricPack("fabricapi", "sodium", "freecam"));

        // Freecam isn't out for 26.1 yet, so 1.21.12 is the newest version everything works on
        assertEquals("1.21.12", plan.targetMinecraftVersion);
        assertEquals(3, plan.updates.size());
        assertTrue(plan.hasUpdates());
    }

    @Test
    public void resourcePacksMustBeAvailableToo() throws Exception {
        FakeSource source = new FakeSource();
        source.availability.put("sodium", Arrays.asList("1.21.11", "1.21.12", "26.1"));
        source.availability.put("rp1", Arrays.asList("1.21.11"));

        UpdatePlan plan = new UpdatePlanner(source).plan(fabricPack("sodium", "rp1"));

        assertFalse(plan.changesMinecraftVersion());
        assertFalse(plan.hasUpdates());
    }

    @Test
    public void staysPutWhenFabricIsntOutForNewVersion() throws Exception {
        FakeSource source = new FakeSource();
        source.fabricVersions.remove("26.1");
        source.fabricVersions.remove("1.21.12");
        source.availability.put("sodium", Arrays.asList("1.21.11", "1.21.12", "26.1"));

        assertFalse(new UpdatePlanner(source).plan(fabricPack("sodium")).changesMinecraftVersion());
    }

    @Test
    public void skipsVersionsTheLauncherCantInstallYet() throws Exception {
        FakeSource source = new FakeSource();
        source.availability.put("sodium", Arrays.asList("1.21.11", "1.21.12", "26.1"));

        UpdatePlan plan = new UpdatePlanner(source, version -> !version.equals("26.1"))
                .plan(fabricPack("sodium"));

        assertEquals("1.21.12", plan.targetMinecraftVersion);
    }

    @Test
    public void unknownFilesBlockMinecraftUpdates() throws Exception {
        FakeSource source = new FakeSource();
        source.availability.put("sodium", Arrays.asList("1.21.11", "1.21.12", "26.1"));

        // "mystery" isn't on Modrinth, so nothing can say it works on a newer version
        UpdatePlan plan = new UpdatePlanner(source).plan(fabricPack("sodium", "mystery"));

        assertFalse(plan.changesMinecraftVersion());
    }

    @Test
    public void defaultsToUpdatingOnlyFabricModpacks() {
        assertTrue(InstanceSnapshot.isAutoUpdatable(null, "Fabric"));
        assertFalse(InstanceSnapshot.isAutoUpdatable(null, "Forge"));
        assertFalse(InstanceSnapshot.isAutoUpdatable(null, null));
        assertTrue(InstanceSnapshot.isAutoUpdatable(true, "Forge"));
        assertFalse(InstanceSnapshot.isAutoUpdatable(false, "Fabric"));
    }
}
