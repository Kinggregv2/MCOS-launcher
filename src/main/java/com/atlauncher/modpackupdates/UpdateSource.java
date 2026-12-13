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
import java.util.List;
import java.util.Map;

/**
 * Where version information comes from (Modrinth and the Fabric meta server). An interface so the planner can be
 * tested without the network.
 */
public interface UpdateSource {
    /**
     * @return Minecraft release versions (no snapshots), newest first
     */
    List<String> releasesNewestFirst() throws IOException;

    /**
     * @return for each SHA-1 that Modrinth knows, the newest version of that project for the given loaders and
     *         Minecraft version; hashes without such a version are left out
     */
    Map<String, ModrinthFileVersion> latestVersions(List<String> sha1s, List<String> loaders, String minecraftVersion)
            throws IOException;

    /**
     * @return if Fabric can be installed for this Minecraft version
     */
    boolean fabricSupports(String minecraftVersion) throws IOException;

    /**
     * @return the newest version of a Modrinth project for the given loaders and Minecraft version, or null
     */
    default ModrinthFileVersion newestProjectVersion(String projectId, List<String> loaders, String minecraftVersion)
            throws IOException {
        return null;
    }
}
