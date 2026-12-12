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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import com.atlauncher.modpackupdates.InstanceSnapshot;

/**
 * MC OS: the launcher's Play button hands the instance to Prism Launcher. The instance stays the launcher's (its
 * folder is the game folder); Prism gets an instance named "mcos-FOLDER" that links to it, and starts the game with
 * its own Microsoft sign-in. Prism itself is never seen: no window, no console, no tray icon.
 */
public final class PrismBridge {
    private PrismBridge() {
    }

    /**
     * @return if Play should go through Prism: on Linux, with Prism installed, unless turned off with
     *         -Dmcos.playWithPrism=false or MCOS_PLAY_WITH_PRISM=0
     */
    public static boolean enabled() {
        if ("false".equalsIgnoreCase(System.getProperty("mcos.playWithPrism"))
                || "0".equals(System.getenv("MCOS_PLAY_WITH_PRISM"))) {
            return false;
        }
        return PrismInstall.find() != null;
    }

    public static String prismId(Path launcherInstanceDir) {
        String name = launcherInstanceDir.getFileName().toString().replaceAll("[^A-Za-z0-9._-]", "_");
        return "mcos-" + name;
    }

    public static PrismInstance.Spec spec(String name, String minecraftVersion, String loaderType,
            String loaderVersion, Integer maximumMemory, Path gameDir) {
        PrismInstance.Spec spec = new PrismInstance.Spec();
        spec.name = name;
        spec.minecraftVersion = minecraftVersion;
        spec.loaderType = loaderType == null ? null : loaderType.toLowerCase(Locale.ENGLISH).replace(" ", "");
        spec.loaderVersion = loaderVersion;
        spec.maximumMemory = maximumMemory;
        spec.gameDir = gameDir.toAbsolutePath();
        return spec;
    }

    public static PrismInstance.Spec spec(InstanceSnapshot instance) {
        return spec(instance.name, instance.minecraftVersion, instance.loaderType, instance.loaderVersion,
                instance.maximumMemory, instance.dir);
    }

    /**
     * Writes (or refreshes) the Prism copy of an instance.
     *
     * @return the Prism instance id
     */
    public static String mirror(PrismInstall prism, PrismInstance.Spec spec) throws IOException {
        String id = prismId(spec.gameDir);
        if (prism.flatpak) {
            allowFlatpakAccess(spec.gameDir);
        }
        PrismInstance.write(prism.instancesDir().resolve(id), spec);
        return id;
    }

    /**
     * Mirrors every instance of the launcher in this working directory into Prism.
     *
     * @return how many failed
     */
    public static int mirrorAll(Path workingDir, java.util.function.Consumer<String> out) throws IOException {
        PrismInstall prism = PrismInstall.find();
        if (prism == null) {
            out.accept("Prism Launcher isn't installed");
            return 1;
        }
        int failed = 0;
        for (InstanceSnapshot instance : InstanceSnapshot.readAll(workingDir.resolve("instances"))) {
            if (!PrismInstance.supportsLoader(instance.loaderType)) {
                continue;
            }
            try {
                out.accept(instance.name + " -> " + mirror(prism, spec(instance)));
            } catch (IOException e) {
                failed++;
                out.accept("Couldn't put " + instance.name + " into Prism Launcher: " + e.getMessage());
            }
        }
        return failed;
    }

    /** Thrown when Prism has to be set up (signed in) once before it can play anything. */
    public static final class NeedsSignInException extends IOException {
        NeedsSignInException() {
            super("Sign in to your Microsoft account in the window that just opened, then press Play again."
                    + " This is only needed once.");
        }
    }

    /**
     * Mirrors the instance and starts it in Prism, which stays invisible (no window, no console): only the game
     * shows. The one exception is the very first time, when Prism needs the player to sign in: then Prism's own
     * setup window is opened and {@link NeedsSignInException} is thrown.
     *
     * @param offlineName play offline with this name, or null to use Prism's account normally
     */
    public static void play(PrismInstance.Spec spec, String offlineName) throws IOException {
        PrismInstall prism = PrismInstall.find();
        if (prism == null) {
            throw new IOException("Prism Launcher isn't installed");
        }
        String id = mirror(prism, spec);
        Files.createDirectories(prism.dataDir);
        java.io.File log = prism.dataDir.resolve("mcos-play.log").toFile();

        if (!prism.isSetUp()) {
            new ProcessBuilder(prism.command).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.appendTo(log)).start();
            throw new NeedsSignInException();
        }
        hideWindows(prism);

        List<String> command = new ArrayList<>(prism.command);
        command.addAll(Arrays.asList("--launch", id));
        if (offlineName != null && !offlineName.isEmpty()) {
            command.addAll(Arrays.asList("--offline", offlineName));
        }
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(log));
        // Prism's windows and dialogs go nowhere; the game itself uses GLFW, which this doesn't touch
        builder.environment().put("QT_QPA_PLATFORM", "offscreen");
        builder.start();
    }

    /**
     * Prism settings that keep it out of sight: no console window, and it quits when the game closes (it has no
     * tray icon).
     */
    static void hideWindows(PrismInstall prism) throws IOException {
        Path cfg = prism.dataDir.resolve("prismlauncher.cfg");
        java.util.Map<String, String> settings = new java.util.LinkedHashMap<>();
        settings.put("ShowConsole", "false");
        settings.put("ShowConsoleOnError", "false");
        settings.put("AutoCloseConsole", "true");
        settings.put("CloseAfterLaunch", "false");
        settings.put("QuitAfterGameStop", "true");
        List<String> lines = PrismInstance.readLines(cfg);
        byte[] updated = IniFile.set(lines, "General", settings);
        if (!new String(updated, java.nio.charset.StandardCharsets.UTF_8)
                .equals(String.join("\n", lines) + (lines.isEmpty() ? "" : "\n"))) {
            Files.write(cfg, updated);
        }
    }

    /**
     * Flatpak Prism can only follow the link to the game folder if it may see that folder.
     */
    private static void allowFlatpakAccess(Path dir) {
        try {
            new ProcessBuilder("flatpak", "override", "--user", "--filesystem=" + dir.toAbsolutePath(),
                    PrismInstall.FLATPAK_ID).inheritIO().start().waitFor();
        } catch (IOException | InterruptedException e) {
            // Prism will say the folder is missing
        }
    }
}
