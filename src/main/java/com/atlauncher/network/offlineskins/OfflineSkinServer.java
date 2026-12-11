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
package com.atlauncher.network.offlineskins;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Signature;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import com.atlauncher.data.MicrosoftAccount;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.freeutils.httpserver.HTTPServer;

/**
 * A tiny skin server on 127.0.0.1 that speaks the Yggdrasil API used by authlib-injector, so offline accounts can see
 * their own custom skin in game.
 *
 * Only offline accounts that have a custom skin are served; everything else gets "no such profile".
 */
public class OfflineSkinServer {
    private static final Gson GSON = new Gson();

    private final Supplier<List<MicrosoftAccount>> accounts;
    private final Path skinsDir;
    private final KeyPair keys;
    private final Map<String, Path> textures = new ConcurrentHashMap<>();
    private HTTPServer server;
    private int port;

    public OfflineSkinServer(Supplier<List<MicrosoftAccount>> accounts, Path skinsDir) {
        this.accounts = accounts;
        this.skinsDir = skinsDir;

        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(4096);
            this.keys = generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public synchronized void start() throws IOException {
        if (server != null) {
            return;
        }

        HTTPServer httpServer = new HTTPServer(0) {
            @Override
            protected ServerSocket createServerSocket() throws IOException {
                // only reachable from this computer
                ServerSocket socket = new ServerSocket(0, 50, InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 }));
                OfflineSkinServer.this.port = socket.getLocalPort();
                return socket;
            }

            @Override
            protected void handleMethod(HTTPServer.Request req, HTTPServer.Response res) throws IOException {
                // every path goes to our own router (jlhttp contexts only match exact paths)
                if ("GET".equals(req.getMethod()) || "POST".equals(req.getMethod())) {
                    handle(req, res);
                } else {
                    res.sendError(405);
                }
            }
        };
        httpServer.start();
        server = httpServer;
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop();
            server = null;
        }
    }

    /**
     * @return the API root to give to authlib-injector, e.g. http://127.0.0.1:12345/
     */
    public String getUrl() {
        return "http://127.0.0.1:" + port + "/";
    }

    public static boolean hasCustomSkin(MicrosoftAccount account, Path skinsDir) {
        return account != null && account.offline && account.customSkin
                && Files.exists(skinsDir.resolve(account.getUUIDNoDashes() + ".png"));
    }

    private int handle(HTTPServer.Request req, HTTPServer.Response res) throws IOException {
        String path = req.getPath();

        if (path.equals("/")) {
            return json(res, metadata());
        }

        if (path.startsWith("/sessionserver/session/minecraft/profile/")) {
            MicrosoftAccount account = byUuid(path.substring("/sessionserver/session/minecraft/profile/".length()));
            return account == null ? noContent(res) : json(res, profile(account, true));
        }

        if (path.equals("/sessionserver/session/minecraft/join") && "POST".equals(req.getMethod())) {
            return noContent(res);
        }

        if (path.equals("/sessionserver/session/minecraft/hasJoined")) {
            MicrosoftAccount account = byName(req.getParams().get("username"));
            return account == null ? noContent(res) : json(res, profile(account, true));
        }

        if (path.equals("/api/profiles/minecraft") && "POST".equals(req.getMethod())) {
            JsonArray result = new JsonArray();
            JsonElement names = JsonParser.parseString(readBody(req.getBody()));
            if (names.isJsonArray()) {
                for (JsonElement name : names.getAsJsonArray()) {
                    MicrosoftAccount account = byName(name.getAsString());
                    if (account != null) {
                        result.add(profile(account, false));
                    }
                }
            }
            return json(res, result);
        }

        if (path.startsWith("/api/users/profiles/minecraft/")) {
            MicrosoftAccount account = byName(path.substring("/api/users/profiles/minecraft/".length()));
            return account == null ? noContent(res) : json(res, profile(account, false));
        }

        if (path.startsWith("/textures/")) {
            Path file = textures.get(path.substring("/textures/".length()));
            if (file == null || !Files.exists(file)) {
                return notFound(res);
            }
            byte[] png = Files.readAllBytes(file);
            res.sendHeaders(200, png.length, -1, null, "image/png", null);
            try (OutputStream out = res.getBody()) {
                out.write(png);
            }
            return 0;
        }

        if (path.equals("/minecraftservices/player/attributes")) {
            return json(res, GSON.fromJson("{\"privileges\":{\"onlineChat\":{\"enabled\":true},"
                    + "\"multiplayerServer\":{\"enabled\":true},\"multiplayerRealms\":{\"enabled\":false},"
                    + "\"telemetry\":{\"enabled\":false}},\"profanityFilterPreferences\":{\"profanityFilterOn\":false}}",
                    JsonObject.class));
        }

        if (path.equals("/minecraftservices/privacy/blocklist")) {
            return json(res, GSON.fromJson("{\"blockedProfiles\":[]}", JsonObject.class));
        }

        return notFound(res);
    }

    private JsonObject metadata() {
        JsonObject meta = new JsonObject();
        meta.addProperty("serverName", "MC OS Offline Skins");
        meta.addProperty("implementationName", "MC OS");
        meta.addProperty("implementationVersion", "1");

        JsonArray skinDomains = new JsonArray();
        skinDomains.add("127.0.0.1");

        JsonObject root = new JsonObject();
        root.add("meta", meta);
        root.add("skinDomains", skinDomains);
        root.addProperty("signaturePublickey", "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getMimeEncoder(76, "\n".getBytes(StandardCharsets.US_ASCII))
                        .encodeToString(keys.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n");
        return root;
    }

    private JsonObject profile(MicrosoftAccount account, boolean withTextures) throws IOException {
        JsonObject profile = new JsonObject();
        profile.addProperty("id", account.getUUIDNoDashes());
        profile.addProperty("name", account.minecraftUsername);

        if (!withTextures) {
            return profile;
        }

        Path skin = skinsDir.resolve(account.getUUIDNoDashes() + ".png");
        String hash = sha256(Files.readAllBytes(skin));
        textures.put(hash, skin);

        JsonObject skinTexture = new JsonObject();
        skinTexture.addProperty("url", getUrl() + "textures/" + hash);
        if (account.skinSlim) {
            JsonObject metadata = new JsonObject();
            metadata.addProperty("model", "slim");
            skinTexture.add("metadata", metadata);
        }

        JsonObject texturesObject = new JsonObject();
        texturesObject.add("SKIN", skinTexture);

        JsonObject value = new JsonObject();
        value.addProperty("timestamp", System.currentTimeMillis());
        value.addProperty("profileId", account.getUUIDNoDashes());
        value.addProperty("profileName", account.minecraftUsername);
        value.add("textures", texturesObject);

        String encoded = Base64.getEncoder().encodeToString(GSON.toJson(value).getBytes(StandardCharsets.UTF_8));

        JsonObject property = new JsonObject();
        property.addProperty("name", "textures");
        property.addProperty("value", encoded);
        property.addProperty("signature", sign(encoded));

        JsonArray properties = new JsonArray();
        properties.add(property);
        profile.add("properties", properties);
        return profile;
    }

    private MicrosoftAccount byUuid(String uuid) {
        String wanted = uuid.replace("-", "").toLowerCase(Locale.ENGLISH);
        for (MicrosoftAccount account : accounts.get()) {
            if (hasCustomSkin(account, skinsDir) && account.getUUIDNoDashes().equalsIgnoreCase(wanted)) {
                return account;
            }
        }
        return null;
    }

    private MicrosoftAccount byName(String name) {
        if (name == null) {
            return null;
        }
        for (MicrosoftAccount account : accounts.get()) {
            if (hasCustomSkin(account, skinsDir) && account.minecraftUsername.equalsIgnoreCase(name)) {
                return account;
            }
        }
        return null;
    }

    private String sign(String data) {
        try {
            Signature signature = Signature.getInstance("SHA1withRSA");
            signature.initSign(keys.getPrivate());
            signature.update(data.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(signature.sign());
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign skin", e);
        }
    }

    private static String sha256(byte[] data) {
        try {
            StringBuilder hex = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(data)) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String readBody(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static int json(HTTPServer.Response res, JsonElement body) throws IOException {
        res.getHeaders().add("Content-Type", "application/json; charset=utf-8");
        res.send(200, GSON.toJson(body));
        return 0;
    }

    private static int noContent(HTTPServer.Response res) throws IOException {
        res.sendHeaders(204);
        return 0;
    }

    private static int notFound(HTTPServer.Response res) throws IOException {
        res.sendError(404);
        return 0;
    }
}
