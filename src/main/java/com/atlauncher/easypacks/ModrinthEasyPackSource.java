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
import java.lang.reflect.Type;
import java.util.Collections;
import java.util.List;

import com.atlauncher.App;
import com.atlauncher.Gsons;
import com.atlauncher.constants.Constants;
import com.atlauncher.data.modrinth.ModrinthVersion;
import com.atlauncher.network.DownloadException;
import com.atlauncher.network.NetworkClient;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import okhttp3.Headers;

/**
 * Mod versions from Modrinth, loader versions from Fabric's and Quilt's own servers.
 */
public class ModrinthEasyPackSource implements EasyPackSource {
    private static Headers headers() {
        if (App.settings == null || App.settings.modrinthApiKey == null || App.settings.modrinthApiKey.isEmpty()) {
            return null;
        }
        return Headers.of("Authorization", App.settings.modrinthApiKey);
    }

    @Override
    public List<ModrinthVersion> versions(String project, List<String> loaders) throws IOException {
        Type type = new TypeToken<List<ModrinthVersion>>() {
        }.getType();
        try {
            List<ModrinthVersion> versions = NetworkClient.getWithThrow(
                    String.format("%s/project/%s/version?loaders=%s", Constants.MODRINTH_API_URL, project,
                            Gsons.DEFAULT_SLIM.toJson(loaders)),
                    headers(), type);
            return versions == null ? Collections.emptyList() : versions;
        } catch (DownloadException e) {
            if (e.statusCode != null && e.statusCode == 404) {
                return Collections.emptyList();
            }
            throw e;
        }
    }

    @Override
    public ModrinthVersion version(String versionId) throws IOException {
        try {
            return NetworkClient.getWithThrow(String.format("%s/version/%s", Constants.MODRINTH_API_URL, versionId),
                    headers(), ModrinthVersion.class);
        } catch (DownloadException e) {
            if (e.statusCode != null && e.statusCode == 404) {
                return null;
            }
            throw e;
        }
    }

    @Override
    public String loaderVersion(String loader, String minecraftVersion) throws IOException {
        String url = "quilt".equals(loader)
                ? String.format("https://meta.quiltmc.org/v3/versions/loader/%s", minecraftVersion)
                : String.format("https://meta.fabricmc.net/v2/versions/loader/%s", minecraftVersion);
        JsonArray versions;
        try {
            versions = NetworkClient.getWithThrow(url, null, JsonArray.class);
        } catch (DownloadException e) {
            if (e.statusCode != null && (e.statusCode == 404 || e.statusCode == 400)) {
                return null;
            }
            throw e;
        }
        return newestStableLoader(versions);
    }

    /**
     * @param versions the loader list from Fabric's or Quilt's meta server, newest first
     */
    static String newestStableLoader(JsonArray versions) {
        if (versions == null) {
            return null;
        }
        String first = null;
        for (JsonElement element : versions) {
            JsonObject loader = element.getAsJsonObject().getAsJsonObject("loader");
            if (loader == null || !loader.has("version")) {
                continue;
            }
            String version = loader.get("version").getAsString();
            if (first == null) {
                first = version;
            }
            boolean stable = loader.has("stable") ? loader.get("stable").getAsBoolean()
                    : !version.contains("beta") && !version.contains("pre") && !version.contains("rc");
            if (stable) {
                return version;
            }
        }
        return first;
    }
}
