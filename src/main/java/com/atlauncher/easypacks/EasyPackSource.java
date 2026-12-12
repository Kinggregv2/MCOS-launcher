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
import java.util.List;

import com.atlauncher.data.modrinth.ModrinthVersion;

/**
 * Where the resolver gets mod versions and loader versions from (Modrinth and the loader's own servers in the
 * launcher, a fake in tests).
 */
public interface EasyPackSource {
    /**
     * @param project Modrinth project ID or slug
     * @param loaders Modrinth loader names, any of which may match
     * @return every version of the project for those loaders, or an empty list if the project doesn't exist
     */
    List<ModrinthVersion> versions(String project, List<String> loaders) throws IOException;

    /**
     * @return one version by its Modrinth version ID, or null
     */
    ModrinthVersion version(String versionId) throws IOException;

    /**
     * @param loader "fabric" or "quilt"
     * @return the newest stable loader version for that Minecraft version, or null if there is none
     */
    String loaderVersion(String loader, String minecraftVersion) throws IOException;
}
