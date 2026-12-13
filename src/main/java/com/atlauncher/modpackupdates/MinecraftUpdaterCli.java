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
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import com.atlauncher.prism.PrismBridge;
import com.atlauncher.prism.PrismInstall;

/**
 * The Minecraft updater's command line (MC OS runs it at every boot through /usr/libexec/mcos-minecraft-updater):
 *
 * <pre>
 *   MinecraftUpdaterCli check --working-dir DIR [--once-per-boot]   check, test and put in updates
 *   MinecraftUpdaterCli apply --working-dir DIR                     only put in updates already tested (fast)
 *   MinecraftUpdaterCli sync-prism --working-dir DIR                write every instance into Prism Launcher
 * </pre>
 *
 * Runs without a window. What it did is logged to minecraft-updater/updater.log; anything the player should know
 * (updated, or held back because the game crashed) is shown as one desktop notification.
 */
public final class MinecraftUpdaterCli {
    private MinecraftUpdaterCli() {
    }

    public static void main(String[] args) throws Exception {
        String command = args.length > 0 ? args[0] : "";
        Path dir = null;
        boolean oncePerBoot = false;
        for (int i = 1; i < args.length; i++) {
            if (args[i].equals("--working-dir") && i + 1 < args.length) {
                dir = Paths.get(args[++i]);
            } else if (args[i].equals("--once-per-boot")) {
                oncePerBoot = true;
            }
        }
        if (dir == null || !(command.equals("check") || command.equals("apply") || command.equals("sync-prism"))) {
            System.err.println("usage: check|apply|sync-prism --working-dir DIR [--once-per-boot]");
            System.exit(2);
            return;
        }

        Path home = dir.resolve("minecraft-updater");
        Files.createDirectories(home);
        Consumer<String> out = logTo(home.resolve("updater.log"), System.out);

        if (command.equals("sync-prism")) {
            System.exit(PrismBridge.mirrorAll(dir, out) == 0 ? 0 : 1);
            return;
        }

        MinecraftUpdater updater = new MinecraftUpdater(dir, out);
        if (command.equals("apply")) {
            updater.applyPending();
            notify(updater.summary());
            return;
        }

        if (oncePerBoot) {
            String boot = bootId();
            Path stamp = home.resolve("last-boot");
            if (boot != null && Files.exists(stamp)
                    && boot.equals(new String(Files.readAllBytes(stamp), StandardCharsets.UTF_8).trim())) {
                out.accept("Already checked since this boot");
                return;
            }
            if (boot != null) {
                Files.write(stamp, boot.getBytes(StandardCharsets.UTF_8));
            }
        }

        out.accept("## Minecraft updater started (Prism Launcher: "
                + (PrismInstall.find() == null ? "not installed" : PrismInstall.find().dataDir) + ")");
        int failed = updater.check();
        notify(updater.summary());
        out.accept("## Minecraft updater finished");
        System.exit(failed == 0 ? 0 : 1);
    }

    private static String bootId() {
        try {
            return new String(Files.readAllBytes(Paths.get("/proc/sys/kernel/random/boot_id")),
                    StandardCharsets.US_ASCII).trim();
        } catch (IOException e) {
            return null;
        }
    }

    private static Consumer<String> logTo(Path file, PrintStream console) {
        // a fresh log each run (the last run is enough to see what happened)
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // appended to instead
        }
        SimpleDateFormat time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH);
        return line -> {
            console.println(line);
            try {
                Files.write(file, ("[" + time.format(new Date()) + "] " + line + "\n").getBytes(StandardCharsets.UTF_8),
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException ignored) {
                // the console still has it
            }
        };
    }

    private static void notify(List<String> summary) {
        if (summary.isEmpty()) {
            return;
        }
        StringBuilder body = new StringBuilder();
        for (String line : summary) {
            body.append(body.length() == 0 ? "" : "\n").append(line);
        }
        try {
            new ProcessBuilder("notify-send", "--app-name=Minecraft updater", "--icon=minecraft",
                    "Minecraft updater", body.toString()).inheritIO().start().waitFor();
        } catch (IOException | InterruptedException ignored) {
            // no notifications on this desktop
        }
    }
}
