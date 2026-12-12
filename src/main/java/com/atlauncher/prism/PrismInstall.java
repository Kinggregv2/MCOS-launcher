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
package com.atlauncher.prism;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * MC OS: where Prism Launcher is on this computer. MC OS uses an unmodified Prism Launcher to start the game (so its
 * Microsoft sign-in works); this launcher manages the instances and mirrors them into Prism.
 */
public final class PrismInstall {
    public static final String FLATPAK_ID = "org.prismlauncher.PrismLauncher";

    /** How to start Prism, without arguments. */
    public final List<String> command;
    /** Prism's own data folder (prismlauncher.cfg, accounts.json, instances, libraries...). */
    public final Path dataDir;
    public final boolean flatpak;

    PrismInstall(List<String> command, Path dataDir, boolean flatpak) {
        this.command = Collections.unmodifiableList(new ArrayList<>(command));
        this.dataDir = dataDir;
        this.flatpak = flatpak;
    }

    /**
     * @return the installed Prism Launcher, or null if there's none (or this isn't Linux)
     */
    public static PrismInstall find() {
        if (!System.getProperty("os.name", "").toLowerCase().contains("linux")) {
            return null;
        }

        String override = System.getenv("MCOS_PRISM_COMMAND");
        Path native_ = override != null && !override.isEmpty() ? Paths.get(override) : onPath("prismlauncher");
        if (native_ != null && Files.isExecutable(native_)) {
            return new PrismInstall(Collections.singletonList(native_.toString()), dataHome().resolve("PrismLauncher"),
                    false);
        }

        Path home = Paths.get(System.getProperty("user.home"));
        if (Files.isDirectory(Paths.get("/var/lib/flatpak/app", FLATPAK_ID))
                || Files.isDirectory(dataHome().resolve("flatpak/app").resolve(FLATPAK_ID))) {
            return new PrismInstall(Arrays.asList("flatpak", "run", FLATPAK_ID),
                    home.resolve(".var/app").resolve(FLATPAK_ID).resolve("data/PrismLauncher"), true);
        }
        return null;
    }

    public Path instancesDir() {
        return dataDir.resolve("instances");
    }

    /**
     * @return if Prism has been set up (its first-start questions answered and an account added)
     */
    public boolean isSetUp() {
        if (!Files.isRegularFile(dataDir.resolve("prismlauncher.cfg"))) {
            return false;
        }
        try (java.io.Reader reader = Files.newBufferedReader(dataDir.resolve("accounts.json"),
                java.nio.charset.StandardCharsets.UTF_8)) {
            com.google.gson.JsonObject json = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
            return json.has("accounts") && json.getAsJsonArray("accounts").size() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    static Path dataHome() {
        String dataHome = System.getenv("XDG_DATA_HOME");
        return dataHome != null && !dataHome.isEmpty() ? Paths.get(dataHome)
                : Paths.get(System.getProperty("user.home"), ".local", "share");
    }

    static Path onPath(String program) {
        String path = System.getenv("PATH");
        if (path == null) {
            return null;
        }
        for (String dir : path.split(File.pathSeparator)) {
            if (dir.isEmpty()) {
                continue;
            }
            Path candidate = Paths.get(dir, program);
            if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                return candidate;
            }
        }
        return null;
    }
}
