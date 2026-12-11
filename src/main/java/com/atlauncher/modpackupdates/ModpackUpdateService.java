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
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import javax.swing.SwingUtilities;

import com.atlauncher.FileSystem;
import com.atlauncher.Network;
import com.atlauncher.data.DisableableMod;
import com.atlauncher.data.Instance;
import com.atlauncher.data.installables.Installable;
import com.atlauncher.data.installables.VanillaInstallable;
import com.atlauncher.data.minecraft.loaders.LoaderVersion;
import com.atlauncher.managers.InstanceManager;
import com.atlauncher.managers.LogManager;
import com.atlauncher.managers.MinecraftManager;
import com.atlauncher.utils.ModrinthApi;

/**
 * Updates modpacks inside the launcher: checks each one with the {@link UpdatePlanner}, downloads the new files,
 * moves the modpack to the new Minecraft version if there is one, then swaps the files.
 *
 * Progress is reported as lines; lines starting with "## " name the current step (the same convention MC-OS Update
 * uses).
 */
public final class ModpackUpdateService {
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);

    private ModpackUpdateService() {
    }

    public static UpdateSource newSource() {
        return new HttpUpdateSource(Network.USER_AGENT);
    }

    /**
     * Updates every modpack that allows automatic updates. Must not be called on the Swing thread.
     *
     * @return how many modpacks failed to update
     */
    public static int updateAll(Consumer<String> out) {
        List<Instance> instances = new ArrayList<>();
        for (Instance instance : InstanceManager.getInstances()) {
            if (instance.isAutoUpdatable()) {
                instances.add(instance);
            }
        }
        return update(instances, out);
    }

    /**
     * Updates the given modpacks, whether they allow automatic updates or not. Must not be called on the Swing
     * thread.
     *
     * @return how many modpacks failed to update
     */
    public static int update(List<Instance> instances, Consumer<String> out) {
        if (!RUNNING.compareAndSet(false, true)) {
            out.accept("Modpacks are already being updated");
            return 1;
        }

        try {
            HttpUpdateSource source = new HttpUpdateSource(Network.USER_AGENT);
            UpdatePlanner planner = new UpdatePlanner(source, UpdatePlanner.installableIn(FileSystem.BASE_DIR));
            int failed = 0;

            for (Instance instance : instances) {
                out.accept("## Checking " + instance.launcher.name + " for updates...");
                try {
                    UpdatePlan plan = planner.plan(InstanceSnapshot.read(instance.getRoot()));
                    if (!plan.hasUpdates()) {
                        out.accept(instance.launcher.name + " is up to date");
                        for (String blocker : plan.blockers) {
                            out.accept("  can't move to a newer Minecraft version: " + blocker);
                        }
                        continue;
                    }

                    out.accept("## Updating " + plan.describe());
                    apply(instance, plan, source, out);
                    out.accept(instance.launcher.name + " updated");
                } catch (Exception e) {
                    failed++;
                    LogManager.logStackTrace("Failed to update modpack " + instance.launcher.name, e);
                    out.accept("Failed to update " + instance.launcher.name + ": " + e.getMessage());
                }
            }

            return failed;
        } finally {
            RUNNING.set(false);
        }
    }

    private static void apply(Instance instance, UpdatePlan plan, HttpUpdateSource source, Consumer<String> out)
            throws Exception {
        // download and check every new file first, so a failed download changes nothing
        Path temp = Files.createTempDirectory(createTempParent(), "modpack-update");
        List<Path> downloaded = new ArrayList<>();
        try {
            for (UpdatePlan.FileUpdate update : plan.updates) {
                out.accept("Downloading " + update.version.fileName);
                Path file = temp.resolve(downloaded.size() + "-" + update.version.fileName);
                download(update.version.url, file);
                if (!update.version.sha1.equalsIgnoreCase(InstanceSnapshot.sha1(file))) {
                    throw new IOException("Downloaded " + update.version.fileName + " is damaged (checksum mismatch)");
                }
                downloaded.add(file);
            }

            Instance target = instance;
            if (plan.changesMinecraftVersion()) {
                out.accept("## Moving " + instance.launcher.name + " to Minecraft " + plan.targetMinecraftVersion);
                target = changeMinecraftVersion(instance, plan.targetMinecraftVersion, source);
            }

            for (int i = 0; i < plan.updates.size(); i++) {
                replace(target, plan.updates.get(i), downloaded.get(i), out);
            }
            target.save();
        } finally {
            com.atlauncher.utils.FileUtils.deleteDirectory(temp);
        }
    }

    private static Path createTempParent() throws IOException {
        Files.createDirectories(FileSystem.TEMP);
        return FileSystem.TEMP;
    }

    private static Instance changeMinecraftVersion(Instance instance, String minecraftVersion,
            HttpUpdateSource source) throws Exception {
        LoaderVersion loader = null;
        if (instance.launcher.loaderVersion != null && instance.launcher.loaderVersion.isFabric()) {
            loader = new LoaderVersion(source.latestStableFabricLoader(), false, "Fabric");
        }

        Installable installable = new VanillaInstallable(MinecraftManager.getMinecraftVersion(minecraftVersion),
                loader, instance.launcher.description);
        installable.instance = instance;
        installable.instanceName = instance.launcher.name;
        installable.isReinstall = true;
        installable.isServer = false;
        installable.saveMods = true;

        // the installer shows its own progress window, so run it on the Swing thread
        boolean[] success = new boolean[1];
        SwingUtilities.invokeAndWait(() -> success[0] = installable.startInstall());
        if (!success[0]) {
            throw new IOException("Installing Minecraft " + minecraftVersion + " failed");
        }

        // reinstalling replaces the instance object
        for (Instance updated : InstanceManager.getInstances()) {
            if (updated.getRoot().equals(instance.getRoot())) {
                return updated;
            }
        }
        return instance;
    }

    private static void replace(Instance instance, UpdatePlan.FileUpdate update, Path downloaded,
            Consumer<String> out) throws IOException {
        DisableableMod mod = null;
        for (DisableableMod candidate : instance.launcher.mods) {
            if (candidate.file.equals(update.item.file) && candidate.type.toString().equals(update.item.type)) {
                mod = candidate;
                break;
            }
        }
        if (mod == null) {
            throw new IOException(update.item.file + " is no longer in the modpack");
        }

        Path oldPath = mod.getPath(instance);
        Path newPath = oldPath.getParent().resolve(update.version.fileName);
        Files.createDirectories(newPath.getParent());
        Files.move(downloaded, newPath, StandardCopyOption.REPLACE_EXISTING);
        if (!oldPath.equals(newPath)) {
            Files.deleteIfExists(oldPath);
        }

        mod.file = update.version.fileName;
        mod.version = update.version.versionNumber;
        try {
            mod.modrinthVersion = ModrinthApi.getVersionFromSha1Hash(update.version.sha1);
        } catch (Exception e) {
            LogManager.logStackTrace("Couldn't load Modrinth details for " + mod.file, e);
        }
        out.accept("Updated " + update.item.file + " to " + update.version.fileName);
    }

    private static void download(String url, Path to) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestProperty("User-Agent", Network.USER_AGENT);
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(60000);
        if (connection.getResponseCode() / 100 != 2) {
            throw new IOException("Downloading " + url + " failed with HTTP " + connection.getResponseCode());
        }
        try (InputStream in = connection.getInputStream()) {
            Files.copy(in, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
