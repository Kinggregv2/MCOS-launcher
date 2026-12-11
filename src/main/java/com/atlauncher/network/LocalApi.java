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
package com.atlauncher.network;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jetbrains.annotations.NotNull;

import com.atlauncher.Network;
import com.atlauncher.managers.LogManager;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

/**
 * MC OS: answers the launcher's GraphQL requests (meant for ATLauncher's API) inside the launcher. Mod loader
 * versions come straight from Fabric, Legacy Fabric, Quilt, Forge and NeoForge; everything else ATLauncher's API
 * offered (news, statistics, ATLauncher's packs, Paper/Purpur) answers with no data. Nothing is sent to ATLauncher.
 */
public final class LocalApi implements Interceptor {
    public static final LocalApi INSTANCE = new LocalApi();

    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private static final String FABRIC_META = "https://meta.fabricmc.net/v2/versions/loader";
    private static final String LEGACY_FABRIC_META = "https://meta.legacyfabric.net/v2/versions/loader";
    private static final String QUILT_META = "https://meta.quiltmc.org/v3/versions/loader";
    private static final String FORGE_METADATA = "https://maven.minecraftforge.net/net/minecraftforge/forge/maven-metadata.xml";
    private static final String FORGE_PROMOTIONS = "https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json";
    private static final String NEOFORGE_METADATA = "https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml";
    private static final String NEOFORGE_1201_METADATA = "https://maven.neoforged.net/releases/net/neoforged/forge/maven-metadata.xml";

    private static final long CACHE_MILLIS = 10 * 60 * 1000;
    private static final Map<String, String> cache = new HashMap<>();
    private static final Map<String, Long> cacheTimes = new HashMap<>();

    private LocalApi() {
    }

    @NotNull
    @Override
    public Response intercept(@NotNull Chain chain) {
        Request request = chain.request();
        JsonElement data = JsonNull.INSTANCE;
        try {
            JsonObject body = readBody(request);
            String operation = body.has("operationName") && !body.get("operationName").isJsonNull()
                    ? body.get("operationName").getAsString()
                    : "";
            String query = body.has("query") && !body.get("query").isJsonNull() ? body.get("query").getAsString()
                    : "";
            JsonObject variables = body.has("variables") && body.get("variables").isJsonObject()
                    ? body.getAsJsonObject("variables")
                    : new JsonObject();
            data = answer(operation, query, variables);
        } catch (Exception e) {
            LogManager.logStackTrace("Couldn't answer " + request.url(), e);
        }

        JsonObject result = new JsonObject();
        result.add("data", data);
        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Cache-Control", "no-store")
                .body(ResponseBody.create(JSON, result.toString())).build();
    }

    private static JsonObject readBody(Request request) throws IOException {
        if (request.body() == null) {
            JsonObject fromUrl = new JsonObject();
            HttpUrl url = request.url();
            if (url.queryParameter("operationName") != null) {
                fromUrl.addProperty("operationName", url.queryParameter("operationName"));
            }
            if (url.queryParameter("query") != null) {
                fromUrl.addProperty("query", url.queryParameter("query"));
            }
            if (url.queryParameter("variables") != null) {
                fromUrl.add("variables", JsonParser.parseString(url.queryParameter("variables")));
            }
            return fromUrl;
        }
        Buffer buffer = new Buffer();
        request.body().writeTo(buffer);
        return JsonParser.parseString(buffer.readUtf8()).getAsJsonObject();
    }

    private static JsonElement answer(String operation, String query, JsonObject variables) throws IOException {
        JsonObject data = new JsonObject();
        switch (operation) {
            case "GetFabricLoaderVersion":
                data.add("fabricLoaderVersion", profileLoader(FABRIC_META, "FabricLoaderVersion",
                        string(variables, "fabricVersion"), variables, false));
                return data;
            case "GetLegacyFabricLoaderVersion":
                data.add("legacyFabricLoaderVersion", profileLoader(LEGACY_FABRIC_META, "LegacyFabricLoaderVersion",
                        string(variables, "legacyFabricVersion"), variables, false));
                return data;
            case "GetQuiltLoaderVersion":
                data.add("quiltLoaderVersion", profileLoader(QUILT_META, "QuiltLoaderVersion",
                        string(variables, "quiltVersion"), variables, true));
                return data;
            case "GetLatestFabricLoaderVersion":
                data.add("fabricLoaderVersions", latestLoader(FABRIC_META, "FabricLoaderVersion", false));
                return data;
            case "GetLatestLegacyFabricLoaderVersion":
                data.add("legacyFabricLoaderVersions",
                        latestLoader(LEGACY_FABRIC_META, "LegacyFabricLoaderVersion", false));
                return data;
            case "GetLatestQuiltLoaderVersion":
                data.add("quiltLoaderVersions", latestLoader(QUILT_META, "QuiltLoaderVersion", true));
                return data;
            case "GetForgeLoaderVersion":
                data.add("forgeVersion", forgeVersion(string(variables, "forgeVersion")));
                return data;
            case "GetNeoForgeLoaderVersion":
                data.add("neoForgeVersion", neoForgeVersion(string(variables, "neoForgeVersion")));
                return data;
            default:
                if (operation.endsWith("ForMinecraftVersion")) {
                    data.add("loaderVersions", loaderVersions(string(variables, "minecraftVersion"), query));
                    return data;
                }
                // news, statistics, ATLauncher's packs and contributors: not used by MC OS
                return JsonNull.INSTANCE;
        }
    }

    private static String string(JsonObject variables, String name) {
        return variables.has(name) && !variables.get(name).isJsonNull() ? variables.get(name).getAsString() : null;
    }

    private static boolean flag(JsonObject variables, String name) {
        return variables.has(name) && !variables.get(name).isJsonNull() && variables.get(name).getAsBoolean();
    }

    // ------------------------------------------------------------------ fetching

    private static synchronized String fetch(String url) throws IOException {
        Long time = cacheTimes.get(url);
        if (time != null && System.currentTimeMillis() - time < CACHE_MILLIS) {
            return cache.get(url);
        }
        try (Response response = Network.CLIENT.newCall(new Request.Builder().url(url).build()).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException("HTTP " + response.code() + " fetching " + url);
            }
            String body = response.body().string();
            cache.put(url, body);
            cacheTimes.put(url, System.currentTimeMillis());
            return body;
        }
    }

    private static String url(String base, String... segments) {
        HttpUrl.Builder builder = HttpUrl.get(base).newBuilder();
        for (String segment : segments) {
            builder.addPathSegment(segment);
        }
        return builder.build().toString();
    }

    private static List<String> mavenVersions(String metadataUrl) throws IOException {
        List<String> versions = new ArrayList<>();
        Matcher matcher = Pattern.compile("<version>([^<]+)</version>").matcher(fetch(metadataUrl));
        while (matcher.find()) {
            versions.add(matcher.group(1).trim());
        }
        Collections.reverse(versions); // newest first
        return versions;
    }

    // ------------------------------------------------------------------ Fabric, Legacy Fabric, Quilt

    private static boolean stable(JsonObject loader, boolean quilt) {
        if (!quilt && loader.has("stable")) {
            return loader.get("stable").getAsBoolean();
        }
        return !loader.get("version").getAsString().contains("-");
    }

    private static JsonObject loaderEntry(String typename, JsonObject loader, boolean quilt) {
        JsonObject entry = new JsonObject();
        entry.addProperty("__typename", typename);
        entry.addProperty("version", loader.get("version").getAsString());
        entry.addProperty("stable", stable(loader, quilt));
        return entry;
    }

    private static JsonArray loadersFor(String meta, String typename, String minecraft, boolean quilt)
            throws IOException {
        JsonArray list = new JsonArray();
        for (JsonElement item : JsonParser.parseString(fetch(url(meta, minecraft))).getAsJsonArray()) {
            list.add(loaderEntry(typename, item.getAsJsonObject().getAsJsonObject("loader"), quilt));
        }
        return list;
    }

    private static JsonArray latestLoader(String meta, String typename, boolean quilt) throws IOException {
        JsonArray list = new JsonArray();
        JsonArray all = JsonParser.parseString(fetch(meta)).getAsJsonArray();
        if (all.size() > 0) {
            list.add(loaderEntry(typename, all.get(0).getAsJsonObject(), quilt));
        }
        return list;
    }

    private static JsonElement profileLoader(String meta, String typename, String version, JsonObject variables,
            boolean quilt) throws IOException {
        String minecraft = string(variables, "minecraftVersion");
        if (version == null || minecraft == null) {
            return JsonNull.INSTANCE;
        }
        for (JsonElement item : JsonParser.parseString(fetch(url(meta, minecraft))).getAsJsonArray()) {
            JsonObject loader = item.getAsJsonObject().getAsJsonObject("loader");
            if (!version.equals(loader.get("version").getAsString())) {
                continue;
            }
            JsonObject entry = loaderEntry(typename, loader, quilt);
            if (flag(variables, "includeClientJson")) {
                entry.addProperty("clientJson", fetch(url(meta, minecraft, version, "profile", "json")));
            }
            if (flag(variables, "includeServerJson")) {
                entry.addProperty("serverJson", fetch(url(meta, minecraft, version, "server", "json")));
            }
            return entry;
        }
        return JsonNull.INSTANCE;
    }

    // ------------------------------------------------------------------ Forge

    private static JsonObject forgePromos() {
        try {
            return JsonParser.parseString(fetch(FORGE_PROMOTIONS)).getAsJsonObject().getAsJsonObject("promos");
        } catch (Exception e) {
            return new JsonObject();
        }
    }

    /** "1.20.1-47.2.0" -> "47.2.0"; "1.7.10-10.13.4.1614-1.7.10" -> "10.13.4.1614". */
    private static String forgeShortVersion(String full, String minecraft) {
        String version = full.substring(minecraft.length() + 1);
        return version.endsWith("-" + minecraft) ? version.substring(0, version.length() - minecraft.length() - 1)
                : version;
    }

    private static JsonObject forgeEntry(String full, String minecraft, JsonObject promos) {
        String version = forgeShortVersion(full, minecraft);
        JsonObject entry = new JsonObject();
        entry.addProperty("__typename", "ForgeVersion");
        entry.addProperty("version", version);
        entry.addProperty("rawVersion", full);
        entry.addProperty("minecraft", minecraft);
        entry.addProperty("recommended", promos.has(minecraft + "-recommended")
                && version.equals(promos.get(minecraft + "-recommended").getAsString()));
        for (String part : new String[] { "client", "installer", "server", "universal" }) {
            entry.add(part + "Sha1Hash", JsonNull.INSTANCE);
            entry.add(part + "Size", JsonNull.INSTANCE);
        }
        return entry;
    }

    private static JsonArray forgeFor(String minecraft) throws IOException {
        JsonObject promos = forgePromos();
        JsonArray list = new JsonArray();
        for (String full : mavenVersions(FORGE_METADATA)) {
            if (full.startsWith(minecraft + "-")) {
                list.add(forgeEntry(full, minecraft, promos));
            }
        }
        return list;
    }

    private static JsonElement forgeVersion(String version) throws IOException {
        if (version == null) {
            return JsonNull.INSTANCE;
        }
        for (String full : mavenVersions(FORGE_METADATA)) {
            int dash = full.indexOf('-');
            if (dash > 0 && forgeShortVersion(full, full.substring(0, dash)).equals(version)) {
                return forgeEntry(full, full.substring(0, dash), forgePromos());
            }
        }
        return JsonNull.INSTANCE;
    }

    // ------------------------------------------------------------------ NeoForge

    /** NeoForge numbers its versions after Minecraft's: 1.21.1 -> 21.1.x, 1.21 -> 21.0.x, 26.1 -> 26.1.0.x */
    private static String neoForgePrefix(String minecraft) {
        String[] parts = minecraft.split("\\.");
        if (parts.length >= 2 && parts[0].equals("1")) {
            return parts[1] + "." + (parts.length > 2 ? parts[2] : "0") + ".";
        }
        return parts.length == 2 ? minecraft + ".0." : minecraft + ".";
    }

    private static JsonObject neoForgeEntry(String version, String rawVersion, String minecraft) {
        JsonObject entry = new JsonObject();
        entry.addProperty("__typename", "NeoForgeVersion");
        entry.addProperty("version", version);
        entry.addProperty("rawVersion", rawVersion);
        entry.addProperty("minecraft", minecraft);
        entry.addProperty("recommended", false);
        return entry;
    }

    private static JsonArray neoForgeFor(String minecraft) throws IOException {
        JsonArray list = new JsonArray();
        if (minecraft.equals("1.20.1")) {
            for (String full : mavenVersions(NEOFORGE_1201_METADATA)) {
                if (full.startsWith("1.20.1-")) {
                    list.add(neoForgeEntry(full.substring("1.20.1-".length()), full, minecraft));
                }
            }
            return list;
        }
        String prefix = neoForgePrefix(minecraft);
        for (String version : mavenVersions(NEOFORGE_METADATA)) {
            if (version.startsWith(prefix)) {
                list.add(neoForgeEntry(version, version, minecraft));
            }
        }
        return list;
    }

    private static JsonElement neoForgeVersion(String version) throws IOException {
        if (version == null) {
            return JsonNull.INSTANCE;
        }
        for (String full : mavenVersions(NEOFORGE_1201_METADATA)) {
            if (full.equals("1.20.1-" + version) || full.equals(version)) {
                return neoForgeEntry(full.substring("1.20.1-".length()), full, "1.20.1");
            }
        }
        for (String full : mavenVersions(NEOFORGE_METADATA)) {
            if (full.equals(version)) {
                return neoForgeEntry(full, full, "");
            }
        }
        return JsonNull.INSTANCE;
    }

    // ------------------------------------------------------------------ all loaders for a Minecraft version

    private static boolean asks(String query, String field) {
        return Pattern.compile("(?<![A-Za-z])" + field + "\\s*\\{").matcher(query).find();
    }

    private static JsonArray safely(Loader loader) {
        try {
            return loader.load();
        } catch (Exception e) {
            LogManager.logStackTrace("Couldn't get mod loader versions", e);
            return new JsonArray();
        }
    }

    private interface Loader {
        JsonArray load() throws IOException;
    }

    private static JsonObject loaderVersions(String minecraft, String query) {
        JsonObject versions = new JsonObject();
        versions.addProperty("__typename", "LoaderVersions");
        versions.addProperty("minecraftVersion", minecraft);
        boolean none = minecraft == null;
        versions.add("fabric", none || !asks(query, "fabric") ? new JsonArray()
                : safely(() -> loadersFor(FABRIC_META, "FabricLoaderVersion", minecraft, false)));
        versions.add("legacyfabric", none || !asks(query, "legacyfabric") ? new JsonArray()
                : safely(() -> loadersFor(LEGACY_FABRIC_META, "LegacyFabricLoaderVersion", minecraft, false)));
        versions.add("quilt", none || !asks(query, "quilt") ? new JsonArray()
                : safely(() -> loadersFor(QUILT_META, "QuiltLoaderVersion", minecraft, true)));
        versions.add("forge", none || !asks(query, "forge") ? new JsonArray() : safely(() -> forgeFor(minecraft)));
        versions.add("neoforge", none || !asks(query, "neoforge") ? new JsonArray()
                : safely(() -> neoForgeFor(minecraft)));
        versions.add("paper", new JsonArray()); // server software: not offered by MC OS
        versions.add("purpur", new JsonArray());
        return versions;
    }
}
