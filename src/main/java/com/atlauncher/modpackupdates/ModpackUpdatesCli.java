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
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Command line for MC-OS Update (and anything else) to check and update modpacks:
 *
 * <pre>
 *   ModpackUpdatesCli count  --working-dir DIR                       how many modpacks have updates
 *   ModpackUpdatesCli update --working-dir DIR -- LAUNCHER COMMAND... update them
 * </pre>
 *
 * count runs without a window. update asks the running launcher to do the updates, or starts it (with the command
 * after --) if it isn't running, since moving a modpack to a new Minecraft version uses the launcher's installer.
 * Progress lines starting with "## " name the current step, as MC-OS Update expects.
 */
public final class ModpackUpdatesCli {
    private static final long LAUNCHER_START_TIMEOUT_MS = 5 * 60 * 1000;

    private ModpackUpdatesCli() {
    }

    public static void main(String[] args) throws Exception {
        String command = args.length > 0 ? args[0] : "";
        Path dir = null;
        List<String> launcherCommand = new ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            if (args[i].equals("--working-dir") && i + 1 < args.length) {
                dir = Paths.get(args[++i]);
            } else if (args[i].equals("--")) {
                launcherCommand.addAll(Arrays.asList(args).subList(i + 1, args.length));
                break;
            }
        }

        if (dir == null || !(command.equals("count") || command.equals("update"))) {
            System.err.println("usage: count|update --working-dir DIR [-- LAUNCHER COMMAND...]");
            System.exit(2);
            return;
        }

        if (command.equals("count")) {
            System.out.println(countUpdates(dir));
            return;
        }

        System.exit(update(dir, launcherCommand));
    }

    static int countUpdates(Path dir) throws IOException {
        UpdatePlanner planner = new UpdatePlanner(new HttpUpdateSource("MC OS (modpack updates)"),
                UpdatePlanner.installableIn(dir));
        int count = 0;
        for (InstanceSnapshot instance : InstanceSnapshot.readAll(dir.resolve("instances"))) {
            if (!instance.autoUpdate) {
                continue;
            }
            try {
                if (planner.plan(instance).hasUpdates()) {
                    count++;
                }
            } catch (IOException e) {
                // no internet or Modrinth is down: nothing to count for this one
            }
        }
        return count;
    }

    private static int update(Path dir, List<String> launcherCommand) throws Exception {
        System.out.println("## Checking modpacks for updates...");
        Path configs = dir.resolve("configs");

        int result = LauncherIpc.send(configs, LauncherIpc.COMMAND_UPDATE, System.out::println);
        if (result != -1) {
            return result;
        }

        // the launcher isn't open: only start it if there's something to do
        if (countUpdates(dir) == 0) {
            System.out.println("Modpacks are up to date");
            return 0;
        }

        if (launcherCommand.isEmpty()) {
            System.out.println("The launcher isn't running, so modpacks can't be updated now");
            return 1;
        }

        System.out.println("## Starting MC OS to update modpacks...");
        List<String> start = new ArrayList<>(launcherCommand);
        start.add("--working-dir");
        start.add(dir.toString());
        start.add("--modpack-update-only");
        java.nio.file.Files.createDirectories(dir.resolve("logs"));
        new ProcessBuilder(start).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(dir.resolve("logs/modpack-update.log").toFile()))
                .start();

        long deadline = System.currentTimeMillis() + LAUNCHER_START_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(2000);
            result = LauncherIpc.send(configs, LauncherIpc.COMMAND_UPDATE, System.out::println);
            if (result != -1) {
                return result;
            }
        }

        System.out.println("MC OS didn't start in time, so modpacks weren't updated");
        return 1;
    }
}
