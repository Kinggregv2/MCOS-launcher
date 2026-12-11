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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.atlauncher.data.MicrosoftAccount;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public class OfflineSkinServerTest {
    @TempDir
    Path skins;

    private MicrosoftAccount account;
    private OfflineSkinServer server;
    private byte[] png;

    @BeforeEach
    public void setUp() throws IOException {
        account = MicrosoftAccount.createOffline("Tester");
        account.customSkin = true;
        account.skinSlim = true;
        png = Files.readAllBytes(java.nio.file.Paths.get("src/main/resources/assets/image/skins/default-alex.png"));
        Files.write(skins.resolve(account.getUUIDNoDashes() + ".png"), png);

        MicrosoftAccount noSkin = MicrosoftAccount.createOffline("NoSkin");
        server = new OfflineSkinServer(() -> Arrays.asList(account, noSkin), skins);
        server.start();
    }

    @AfterEach
    public void tearDown() {
        server.stop();
    }

    @Test
    public void servesSignedProfileWithSkin() throws Exception {
        JsonObject meta = JsonParser.parseString(new String(get(""), StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("127.0.0.1", meta.getAsJsonArray("skinDomains").get(0).getAsString());
        String pem = meta.get("signaturePublickey").getAsString();
        PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(Base64.getMimeDecoder()
                .decode(pem.replace("-----BEGIN PUBLIC KEY-----", "").replace("-----END PUBLIC KEY-----", ""))));

        JsonObject profile = JsonParser.parseString(new String(
                get("sessionserver/session/minecraft/profile/" + account.getUUIDNoDashes() + "?unsigned=false"),
                StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("Tester", profile.get("name").getAsString());

        JsonObject property = profile.getAsJsonArray("properties").get(0).getAsJsonObject();
        String value = property.get("value").getAsString();

        Signature signature = Signature.getInstance("SHA1withRSA");
        signature.initVerify(key);
        signature.update(value.getBytes(StandardCharsets.UTF_8));
        assertTrue(signature.verify(Base64.getDecoder().decode(property.get("signature").getAsString())));

        JsonObject textures = JsonParser.parseString(new String(Base64.getDecoder().decode(value),
                StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("textures");
        JsonObject skin = textures.getAsJsonObject("SKIN");
        assertEquals("slim", skin.getAsJsonObject("metadata").get("model").getAsString());

        String url = skin.get("url").getAsString();
        assertTrue(url.startsWith(server.getUrl() + "textures/"));
        assertArrayEquals(png, get(url.substring(server.getUrl().length())));
    }

    @Test
    public void looksUpNamesAndIgnoresAccountsWithoutCustomSkin() throws Exception {
        JsonArray found = JsonParser.parseString(new String(post("api/profiles/minecraft", "[\"tester\",\"NoSkin\"]"),
                StandardCharsets.UTF_8)).getAsJsonArray();
        assertEquals(1, found.size());
        assertEquals(account.getUUIDNoDashes(), found.get(0).getAsJsonObject().get("id").getAsString());

        String noSkinUuid = MicrosoftAccount.createOffline("NoSkin").getUUIDNoDashes();
        assertEquals(204, status("sessionserver/session/minecraft/profile/" + noSkinUuid));
    }

    private int status(String path) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(server.getUrl() + path).openConnection();
        return connection.getResponseCode();
    }

    private byte[] get(String path) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(server.getUrl() + path).openConnection();
        assertEquals(200, connection.getResponseCode());
        return read(connection.getInputStream());
    }

    private byte[] post(String path, String body) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(server.getUrl() + path).openConnection();
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/json");
        try (OutputStream out = connection.getOutputStream()) {
            out.write(body.getBytes(StandardCharsets.UTF_8));
        }
        assertEquals(200, connection.getResponseCode());
        return read(connection.getInputStream());
    }

    private static byte[] read(InputStream in) throws IOException {
        try (InputStream stream = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = stream.read(buffer)) != -1) {
                out.write(buffer, 0, count);
            }
            return out.toByteArray();
        }
    }
}
