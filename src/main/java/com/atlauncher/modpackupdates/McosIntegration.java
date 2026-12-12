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

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;

import com.atlauncher.App;
import com.atlauncher.FileSystem;
import com.atlauncher.managers.LogManager;
import com.atlauncher.utils.OS;

/**
 * Tells MC-OS Update about the launcher: on MC-OS, writes a small "update provider" script that MC-OS Update runs to
 * count and install modpack updates. It's rewritten on every start, so it always points at the current launcher.
 */
public final class McosIntegration {
    private static final Path MCOS_UPDATE = Paths.get("/usr/bin/mcos-update");
    private static final String PROVIDER_NAME = "mcos-launcher-modpacks";

    private McosIntegration() {
    }

    public static void registerUpdateProvider() {
        if (!OS.isLinux() || !Files.exists(MCOS_UPDATE)) {
            return;
        }

        try {
            File jar = new File(App.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (!jar.isFile()) {
                // running from an IDE, not a jar
                return;
            }
            String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();

            Path script = providersDir().resolve(PROVIDER_NAME);
            Files.createDirectories(script.getParent());
            Files.write(script, script(java, jar.getAbsolutePath(), FileSystem.BASE_DIR.toAbsolutePath().toString())
                    .getBytes(StandardCharsets.UTF_8));
            Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"));
        } catch (Exception e) {
            LogManager.logStackTrace("Couldn't register modpack updates with MC-OS Update", e);
        }
    }

    /**
     * MC OS runs the Minecraft updater at every boot through /usr/libexec/mcos-minecraft-updater, which runs this
     * script; it's rewritten on every start so it always points at the current launcher.
     */
    public static void registerMinecraftUpdater() {
        if (!OS.isLinux()) {
            return;
        }
        try {
            File jar = new File(App.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (!jar.isFile()) {
                return;
            }
            String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
            Path script = minecraftUpdaterScript();
            Files.createDirectories(script.getParent());
            Files.write(script, ("#!/bin/sh\n"
                    + "# MC OS launcher: runs the Minecraft updater. Written by the launcher every time it starts.\n"
                    + "# usage: run check|apply|sync-prism [--once-per-boot]\n"
                    + "exec " + quote(java) + " -Djava.awt.headless=true -cp " + quote(jar.getAbsolutePath()) + " "
                    + MinecraftUpdaterCli.class.getName() + " \"$@\" --working-dir "
                    + quote(FileSystem.BASE_DIR.toAbsolutePath().toString()) + "\n").getBytes(StandardCharsets.UTF_8));
            Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"));
        } catch (Exception e) {
            LogManager.logStackTrace("Couldn't register the Minecraft updater", e);
        }
    }

    static Path minecraftUpdaterScript() {
        String dataHome = System.getenv("XDG_DATA_HOME");
        Path base = dataHome != null && !dataHome.isEmpty() ? Paths.get(dataHome)
                : Paths.get(System.getProperty("user.home"), ".local", "share");
        return base.resolve("mcos").resolve("minecraft-updater").resolve("run");
    }

    static Path providersDir() {
        String dataHome = System.getenv("XDG_DATA_HOME");
        Path base = dataHome != null && !dataHome.isEmpty() ? Paths.get(dataHome)
                : Paths.get(System.getProperty("user.home"), ".local", "share");
        return base.resolve("mcos-update").resolve("providers");
    }

    static String script(String java, String jar, String workingDir) {
        return "#!/bin/sh\n"
                + "# MC OS launcher: lets MC-OS Update count and install modpack updates.\n"
                + "# Written by the launcher every time it starts; usage: " + PROVIDER_NAME + " count|update\n"
                + "exec " + quote(java) + " -Djava.awt.headless=true -cp " + quote(jar) + " "
                + ModpackUpdatesCli.class.getName() + " \"$1\" --working-dir " + quote(workingDir) + " -- "
                + quote(java) + " -jar " + quote(jar) + "\n";
    }

    /**
     * Quotes a value for sh.
     */
    static String quote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }
}
