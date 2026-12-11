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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.atlauncher.FileSystem;
import com.atlauncher.data.MicrosoftAccount;
import com.atlauncher.managers.AccountManager;
import com.atlauncher.managers.LogManager;
import com.atlauncher.network.Download;

/**
 * Lets offline accounts see their custom skin in game, by starting Minecraft with authlib-injector pointed at the
 * launcher's own {@link OfflineSkinServer}.
 */
public final class OfflineSkins {
    public static final String AUTHLIB_INJECTOR_VERSION = "1.2.8";
    public static final String AUTHLIB_INJECTOR_URL = "https://github.com/yushijinhun/authlib-injector/releases/download/v"
            + AUTHLIB_INJECTOR_VERSION + "/authlib-injector-" + AUTHLIB_INJECTOR_VERSION + ".jar";

    /**
     * SHA-256 of the authlib-injector jar above. The jar is only downloaded and used when this is set, so a changed or
     * tampered download is never run.
     */
    public static final String AUTHLIB_INJECTOR_SHA256 = "";

    private static OfflineSkinServer server;

    private OfflineSkins() {
    }

    /**
     * @return the extra JVM arguments needed to show the account's custom skin, or none if it doesn't have one or
     *         something went wrong (the game then just starts with the default skin)
     */
    public static synchronized List<String> getJvmArguments(MicrosoftAccount account) {
        if (!OfflineSkinServer.hasCustomSkin(account, FileSystem.SKINS)) {
            return Collections.emptyList();
        }

        if (AUTHLIB_INJECTOR_SHA256.isEmpty()) {
            LogManager.warn("Custom skins for offline accounts are turned off: no authlib-injector checksum is set");
            return Collections.emptyList();
        }

        Path jar = FileSystem.LIBRARIES.resolve("moe/yushi/authlib-injector/" + AUTHLIB_INJECTOR_VERSION
                + "/authlib-injector-" + AUTHLIB_INJECTOR_VERSION + ".jar");

        try {
            Download download = Download.build().setUrl(AUTHLIB_INJECTOR_URL).hash(AUTHLIB_INJECTOR_SHA256)
                    .downloadTo(jar);
            if (download.needToDownload()) {
                LogManager.info("Downloading authlib-injector " + AUTHLIB_INJECTOR_VERSION + " for offline skins");
                download.downloadFile();
            }

            if (!Files.exists(jar)) {
                throw new IllegalStateException("authlib-injector wasn't downloaded");
            }

            if (server == null) {
                server = new OfflineSkinServer(AccountManager::getAccounts, FileSystem.SKINS);
            }
            server.start();
        } catch (Exception e) {
            LogManager.logStackTrace("Couldn't set up custom skin for offline account, using the default skin", e);
            return Collections.emptyList();
        }

        List<String> arguments = new ArrayList<>();
        arguments.add("-javaagent:" + jar.toAbsolutePath() + "=" + server.getUrl());
        // don't show the skin server's name on the title screen
        arguments.add("-Dauthlibinjector.noShowServerName");
        return arguments;
    }
}
