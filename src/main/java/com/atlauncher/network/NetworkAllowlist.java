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
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import org.jetbrains.annotations.NotNull;

import com.atlauncher.managers.LogManager;

import okhttp3.Interceptor;
import okhttp3.Response;

/**
 * MC OS: the only servers the launcher may talk to. Every request (and every redirect) of every HTTP client
 * in the launcher goes through this; anything else fails before a connection is made.
 */
public final class NetworkAllowlist implements Interceptor {
    public static final NetworkAllowlist INSTANCE = new NetworkAllowlist();

    private static final Set<String> HOSTS = new HashSet<>(Arrays.asList(
            // Modrinth (API, mod and modpack files)
            "modrinth.com", "api.modrinth.com", "cdn.modrinth.com",
            // other hosts Modrinth modpacks may list files on (Modrinth's own modpack format allows only these)
            "github.com", "raw.githubusercontent.com", "objects.githubusercontent.com",
            "release-assets.githubusercontent.com", "gitlab.com",
            // GitHub's API: the MC OS mods and apps on github.com/MCOperatingSystem
            "api.github.com",
            // CurseForge mods (API, files, pictures), only used when the launcher has a CurseForge API key
            "api.curseforge.com", "edge.forgecdn.net", "mediafilez.forgecdn.net", "media.forgecdn.net",
            // Microsoft account sign-in and the Minecraft account (tokens, profile, skin)
            "login.live.com", "login.microsoftonline.com", "user.auth.xboxlive.com", "xsts.auth.xboxlive.com",
            "api.minecraftservices.com", "sessionserver.mojang.com", "api.mojang.com", "textures.minecraft.net",
            // Minecraft itself: versions, game files, libraries, sounds, Java
            "launchermeta.mojang.com", "launcher.mojang.com", "piston-meta.mojang.com", "piston-data.mojang.com",
            "libraries.minecraft.net", "resources.download.minecraft.net",
            // mod loaders: Fabric, Legacy Fabric, Quilt, Forge, NeoForge (and the libraries they list)
            "meta.fabricmc.net", "maven.fabricmc.net", "meta.legacyfabric.net", "maven.legacyfabric.net",
            "meta.quiltmc.org", "maven.quiltmc.org", "maven.minecraftforge.net", "files.minecraftforge.net",
            "maven.neoforged.net", "repo1.maven.org", "repo.maven.apache.org"));

    private NetworkAllowlist() {
    }

    public static boolean isAllowed(String host) {
        return host != null && HOSTS.contains(host.toLowerCase(Locale.ROOT));
    }

    public static boolean isAllowedUrl(String url) {
        okhttp3.HttpUrl parsed = okhttp3.HttpUrl.parse(url);
        return parsed != null && isAllowed(parsed.host());
    }

    @NotNull
    @Override
    public Response intercept(@NotNull Chain chain) throws IOException {
        String host = chain.request().url().host();
        if (!isAllowed(host)) {
            LogManager.debug("Blocked connection to " + host + " (not on MC OS's list of allowed servers)");
            throw new IOException("Blocked by MC OS: " + host + " is not an allowed server");
        }
        return chain.proceed(chain.request());
    }
}
