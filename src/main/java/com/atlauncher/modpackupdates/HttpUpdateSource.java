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
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Talks to the Modrinth API and the Fabric meta server directly, so it works with or without the launcher's window.
 */
public class HttpUpdateSource implements UpdateSource {
    private static final String MODRINTH = "https://api.modrinth.com/v2";
    private static final String FABRIC_META = "https://meta.fabricmc.net/v2";
    private static final Gson GSON = new Gson();

    private final String userAgent;
    private List<String> releases;
    private List<String> fabricGameVersions;

    public HttpUpdateSource(String userAgent) {
        this.userAgent = userAgent;
    }

    @Override
    public synchronized List<String> releasesNewestFirst() throws IOException {
        if (releases == null) {
            // Modrinth lists game versions newest first
            List<String> list = new ArrayList<>();
            for (JsonElement element : request("GET", MODRINTH + "/tag/game_version", null).getAsJsonArray()) {
                JsonObject version = element.getAsJsonObject();
                if ("release".equals(version.get("version_type").getAsString())) {
                    list.add(version.get("version").getAsString());
                }
            }
            releases = list;
        }
        return releases;
    }

    @Override
    public Map<String, ModrinthFileVersion> latestVersions(List<String> sha1s, List<String> loaders,
            String minecraftVersion) throws IOException {
        Map<String, ModrinthFileVersion> result = new HashMap<>();
        if (sha1s.isEmpty()) {
            return result;
        }

        JsonObject body = new JsonObject();
        body.add("hashes", GSON.toJsonTree(sha1s));
        body.addProperty("algorithm", "sha1");
        body.add("loaders", GSON.toJsonTree(loaders));
        JsonArray gameVersions = new JsonArray();
        gameVersions.add(minecraftVersion);
        body.add("game_versions", gameVersions);

        JsonObject response = request("POST", MODRINTH + "/version_files/update", body).getAsJsonObject();
        for (Map.Entry<String, JsonElement> entry : response.entrySet()) {
            ModrinthFileVersion version = toFileVersion(entry.getValue().getAsJsonObject());
            if (version != null) {
                result.put(entry.getKey(), version);
            }
        }
        return result;
    }

    @Override
    public ModrinthFileVersion newestProjectVersion(String projectId, List<String> loaders, String minecraftVersion)
            throws IOException {
        JsonArray gameVersions = new JsonArray();
        gameVersions.add(minecraftVersion);
        String url = MODRINTH + "/project/" + encode(projectId) + "/version?loaders=" + encode(GSON.toJson(loaders))
                + "&game_versions=" + encode(GSON.toJson(gameVersions));
        JsonArray versions = request("GET", url, null).getAsJsonArray();
        // newest first; take the newest release, or else the newest of any kind
        JsonObject newest = null;
        for (JsonElement element : versions) {
            JsonObject version = element.getAsJsonObject();
            if (newest == null) {
                newest = version;
            }
            if (version.has("version_type") && "release".equals(version.get("version_type").getAsString())) {
                newest = version;
                break;
            }
        }
        return newest == null ? null : toFileVersion(newest);
    }

    static ModrinthFileVersion toFileVersion(JsonObject version) {
        JsonObject file = primaryFile(version.getAsJsonArray("files"));
        if (file == null) {
            return null;
        }
        JsonObject hashes = file.getAsJsonObject("hashes");
        ModrinthFileVersion result = new ModrinthFileVersion(version.get("id").getAsString(),
                version.get("project_id").getAsString(), version.get("version_number").getAsString(),
                file.get("filename").getAsString(), file.get("url").getAsString(), hashes.get("sha1").getAsString());
        if (hashes.has("sha512")) {
            result.sha512 = hashes.get("sha512").getAsString();
        }
        if (version.has("dependencies") && version.get("dependencies").isJsonArray()) {
            for (JsonElement element : version.getAsJsonArray("dependencies")) {
                JsonObject dependency = element.getAsJsonObject();
                if (dependency.has("dependency_type") && "required".equals(dependency.get("dependency_type")
                        .getAsString()) && dependency.has("project_id") && !dependency.get("project_id").isJsonNull()) {
                    result.requiredProjects.add(dependency.get("project_id").getAsString());
                }
            }
        }
        return result;
    }

    private static String encode(String value) {
        try {
            return java.net.URLEncoder.encode(value, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public synchronized boolean fabricSupports(String minecraftVersion) throws IOException {
        if (fabricGameVersions == null) {
            List<String> list = new ArrayList<>();
            for (JsonElement element : request("GET", FABRIC_META + "/versions/game", null).getAsJsonArray()) {
                list.add(element.getAsJsonObject().get("version").getAsString());
            }
            fabricGameVersions = list;
        }
        return fabricGameVersions.contains(minecraftVersion);
    }

    /**
     * @return the newest stable Fabric loader version
     */
    public String latestStableFabricLoader() throws IOException {
        for (JsonElement element : request("GET", FABRIC_META + "/versions/loader", null).getAsJsonArray()) {
            JsonObject loader = element.getAsJsonObject();
            if (loader.get("stable").getAsBoolean()) {
                return loader.get("version").getAsString();
            }
        }
        throw new IOException("No stable Fabric loader found");
    }

    private static JsonObject primaryFile(JsonArray files) {
        JsonObject first = null;
        for (JsonElement element : files) {
            JsonObject file = element.getAsJsonObject();
            if (file.has("primary") && file.get("primary").getAsBoolean()) {
                return file;
            }
            if (first == null) {
                first = file;
            }
        }
        return first;
    }

    private JsonElement request(String method, String url, JsonElement body) throws IOException {
        HttpURLConnection connection = AllowedConnections.open(url, c -> {
            c.setRequestMethod(method);
            c.setConnectTimeout(20000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", userAgent);
            c.setRequestProperty("Accept", "application/json");
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = c.getOutputStream()) {
                    out.write(GSON.toJson(body).getBytes(StandardCharsets.UTF_8));
                }
            }
        });

        int status = connection.getResponseCode();
        if (status / 100 != 2) {
            throw new IOException(method + " " + url + " failed with HTTP " + status);
        }
        try (InputStream in = connection.getInputStream();
                Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader);
        }
    }
}
