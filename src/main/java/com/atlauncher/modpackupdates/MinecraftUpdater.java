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
import java.io.Reader;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import com.atlauncher.prism.PrismBridge;
import com.atlauncher.prism.PrismInstall;
import com.atlauncher.prism.PrismInstance;
import com.atlauncher.prism.PrismSmokeTest;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * MC OS's Minecraft updater, run at every boot (see {@link MinecraftUpdaterCli}). For every instance it:
 *
 * <ol>
 * <li>asks Modrinth for newer versions of every mod, resource pack and shader pack, and whether all of them are out
 * for a newer Minecraft version (then the instance moves to it), and adds or updates Multi Keybinds;</li>
 * <li>puts the updated files into a copy of the instance and starts that copy through Prism Launcher where nobody
 * sees it, offline, until it reaches the title screen and plays the last world for a bit;</li>
 * <li>keeps the updates only if the game didn't crash. If moving to the newer Minecraft version crashes, it tries
 * again with just the updates for the current version.</li>
 * </ol>
 *
 * Tested updates wait in minecraft-updater/pending until they can be put in: when the launcher's window is closed
 * (it saves instance.json itself) and the instance isn't being played. The launcher also puts them in when it starts.
 * The replaced files are kept in minecraft-updater/backups (the last three updates of each instance).
 */
public final class MinecraftUpdater {
    static final String USER_AGENT = "MC OS (Minecraft updater)";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final int BACKUPS_KEPT = 3;
    /** Worlds bigger than this aren't copied for the test (the title screen test still runs). */
    private static final long MAX_WORLD_BYTES = 2L * 1024 * 1024 * 1024;
    /** Folders of an instance that the test copy leaves out. */
    private static final Set<String> NOT_COPIED = new HashSet<>(Arrays.asList("saves", "logs", "crash-reports",
            "screenshots", "backups", ".cache", "debug", "natives", "bin", ".fabric"));

    /** One change to one instance, saved in pending/NAME/plan.json. */
    static final class Change {
        String type;
        /** The file being replaced, or null when adding. */
        String oldFile;
        String newFile;
        String versionNumber;
        String projectId;
        boolean disabled;
        /** MC OS mods: the repository and release tag, so the launcher still knows where the mod is from. */
        String mcosRepo;
        String mcosVersion;
    }

    static final class Pending {
        String instanceDir;
        String instanceName;
        String fromMinecraft;
        String toMinecraft;
        /** The loader version to switch to (only when the Minecraft version changes), or null. */
        String newLoaderVersion;
        /** Every file of the instance and its SHA-1 when this was planned: if they changed, it's thrown away. */
        Map<String, String> baseFiles = new LinkedHashMap<>();
        List<Change> changes = new ArrayList<>();
        String tested;
    }

    private final Path workingDir;
    private final Path home;
    private final Consumer<String> out;
    private final List<String> summary = new ArrayList<>();

    public MinecraftUpdater(Path workingDir, Consumer<String> out) {
        this.workingDir = workingDir;
        this.home = workingDir.resolve("minecraft-updater");
        this.out = out;
    }

    /** What happened, in a few lines for a notification. */
    public List<String> summary() {
        return summary;
    }

    /**
     * Checks, tests and (when possible) puts in updates for every instance that allows automatic updates.
     *
     * @return how many instances failed
     */
    public int check() throws IOException {
        Files.createDirectories(home);
        try (FileChannel channel = FileChannel.open(home.resolve("lock"), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE); FileLock lock = channel.tryLock()) {
            if (lock == null) {
                out.accept("The Minecraft updater is already running");
                return 0;
            }

            // updates tested last time go in first
            applyPendingLocked();

            HttpUpdateSource source = new HttpUpdateSource(USER_AGENT);
            KeybindBuilds keybinds = KeybindBuilds.download(USER_AGENT);
            if (keybinds.isEmpty()) {
                out.accept("Multi Keybinds builds list not found; leaving the keybind mods as they are");
            }
            PrismInstall prism = PrismInstall.find();

            int failed = 0;
            for (InstanceSnapshot instance : InstanceSnapshot.readAll(workingDir.resolve("instances"))) {
                if (!instance.autoUpdate) {
                    out.accept(instance.name + ": automatic updates are off");
                    continue;
                }
                if (pendingDir(instance.dir).resolve("plan.json").toFile().exists()) {
                    out.accept(instance.name + ": tested updates are already waiting to be put in");
                    continue;
                }
                try {
                    checkInstance(instance, source, keybinds, prism);
                } catch (Exception e) {
                    failed++;
                    out.accept(instance.name + ": couldn't be checked: " + e);
                }
            }

            applyPendingLocked();
            return failed;
        }
    }

    /**
     * Puts in tested updates when the launcher starts, before it reads its instances.
     */
    public static void applyPendingAtLauncherStart(Path workingDir) {
        try {
            MinecraftUpdater updater = new MinecraftUpdater(workingDir,
                    line -> com.atlauncher.managers.LogManager.info("[Minecraft updater] " + line));
            updater.launcherStarting = true;
            updater.applyPending();
        } catch (Exception e) {
            com.atlauncher.managers.LogManager.logStackTrace("Minecraft updater: couldn't put updates in", e);
        }
    }

    /** Set while the launcher itself is starting: its instances aren't loaded yet, so they may change. */
    private boolean launcherStarting;

    /**
     * Puts in the tested updates that can go in now.
     */
    public void applyPending() throws IOException {
        Files.createDirectories(home);
        try (FileChannel channel = FileChannel.open(home.resolve("lock"), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE); FileLock lock = channel.tryLock()) {
            if (lock == null) {
                // a check is running; it puts them in itself when it's done
                return;
            }
            applyPendingLocked();
        }
    }

    private void checkInstance(InstanceSnapshot instance, HttpUpdateSource source, KeybindBuilds keybinds,
            PrismInstall prism) throws IOException {
        out.accept("## Checking " + instance.name);
        if (!PrismInstance.supportsLoader(instance.loaderType)) {
            out.accept(instance.name + ": " + instance.loaderType + " can't be tested through Prism Launcher; skipped");
            return;
        }

        Map<String, KeybindBuilds> mcosBuilds = new HashMap<>();
        UpdatePlanner planner = new UpdatePlanner(source, v -> true).withKeybinds(keybinds)
                .withMcosMods(repo -> mcosBuilds.computeIfAbsent(repo,
                        r -> KeybindBuilds.download("https://github.com/" + r, USER_AGENT)));
        UpdatePlan plan = planner.plan(instance);
        for (String blocker : plan.blockers) {
            out.accept("  note: " + blocker);
        }
        if (!plan.hasUpdates()) {
            out.accept(instance.name + " is up to date");
            return;
        }

        PrismSmokeTest.Result result = stageAndTest(instance, plan, source, prism);
        if (result.outcome == PrismSmokeTest.Outcome.CRASHED && plan.changesMinecraftVersion()) {
            summary.add(instance.name + ": Minecraft " + plan.targetMinecraftVersion + " crashed with its mods; "
                    + "staying on " + instance.minecraftVersion);
            UpdatePlan sameVersion = planner.planForCurrentVersion(instance);
            if (sameVersion.hasUpdates()) {
                plan = sameVersion;
                result = stageAndTest(instance, plan, source, prism);
            } else {
                return;
            }
        }

        if (result.outcome == PrismSmokeTest.Outcome.CRASHED) {
            summary.add(instance.name + ": updates held back, the game crashed with them (" + result.detail + ")");
        } else if (result.outcome == PrismSmokeTest.Outcome.NOT_TESTED) {
            out.accept(instance.name + ": updates not tested, so not put in: " + result.detail);
        }
    }

    /**
     * Downloads the plan's files, tests them in a copy of the instance and, if the game works, saves them as
     * pending.
     */
    private PrismSmokeTest.Result stageAndTest(InstanceSnapshot instance, UpdatePlan plan, HttpUpdateSource source,
            PrismInstall prism) throws IOException {
        out.accept("## Testing " + plan.describe());
        Path pending = pendingDir(instance.dir);
        Path files = pending.resolve("files");
        Path staging = home.resolve("staging").resolve(instance.dir.getFileName().toString());
        PrismSmokeTest.deleteTreeQuietly(pending);
        PrismSmokeTest.deleteTreeQuietly(staging);
        Files.createDirectories(files);

        Pending record = new Pending();
        record.instanceDir = instance.dir.toAbsolutePath().toString();
        record.instanceName = instance.name;
        record.fromMinecraft = instance.minecraftVersion;
        record.toMinecraft = plan.targetMinecraftVersion;
        for (ContentItem item : instance.items) {
            record.baseFiles.put(item.type + "/" + item.file, item.sha1);
        }

        try {
            // download and check every file first
            for (UpdatePlan.FileUpdate update : plan.updates) {
                download(update.version, files);
                Change change = change(update.item.type, update.version, update.item.disabled);
                change.oldFile = update.item.file;
                record.changes.add(change);
            }
            for (ModrinthFileVersion addition : plan.additions) {
                download(addition, files);
                record.changes.add(change("mods", addition, false));
            }

            String loaderVersion = instance.loaderVersion;
            if (plan.changesMinecraftVersion() && "fabric".equals(instance.loaderType)) {
                loaderVersion = source.latestStableFabricLoader();
                record.newLoaderVersion = loaderVersion;
            }

            // the test copy, with the new files in place of the old ones
            copyInstance(instance.dir, staging);
            for (Change change : record.changes) {
                Path folder = folderFor(staging, instance, change);
                if (change.oldFile != null) {
                    Files.deleteIfExists(folder.resolve(change.oldFile));
                }
                Files.createDirectories(folder);
                Files.copy(files.resolve(change.newFile), folder.resolve(change.newFile),
                        StandardCopyOption.REPLACE_EXISTING);
            }
            String world = copyNewestWorld(instance.dir, staging, plan.targetMinecraftVersion);

            PrismSmokeTest test = new PrismSmokeTest(prism, home.resolve("prism-test"), out);
            PrismSmokeTest.Result result = test.run(PrismBridge.spec(instance.name, plan.targetMinecraftVersion,
                    instance.loaderType, loaderVersion, instance.maximumMemory, staging), world);
            out.accept("  test: " + result);

            if (result.outcome == PrismSmokeTest.Outcome.WORKS) {
                record.tested = result.detail;
                try (Writer writer = Files.newBufferedWriter(pending.resolve("plan.json"), StandardCharsets.UTF_8)) {
                    GSON.toJson(record, writer);
                }
            } else {
                PrismSmokeTest.deleteTreeQuietly(pending);
            }
            return result;
        } catch (IOException | RuntimeException e) {
            PrismSmokeTest.deleteTreeQuietly(pending);
            throw e;
        } finally {
            PrismSmokeTest.deleteTreeQuietly(staging);
        }
    }

    private static Change change(String type, ModrinthFileVersion version, boolean disabled) {
        Change change = new Change();
        change.type = type;
        change.newFile = version.fileName;
        change.versionNumber = version.versionNumber;
        change.projectId = version.projectId;
        change.disabled = disabled;
        if (version.mcosRepo != null) {
            change.mcosRepo = version.mcosRepo;
            change.mcosVersion = "v" + version.versionNumber;
        }
        return change;
    }

    /**
     * The folder a changed file goes in: where the old one is, or mods/ for added mods.
     */
    private static Path folderFor(Path instanceDir, InstanceSnapshot instance, Change change) {
        if (change.oldFile != null) {
            for (ContentItem item : instance.items) {
                if (item.file.equals(change.oldFile) && item.type.equals(change.type) && item.path != null) {
                    return instanceDir.resolve(instance.dir.relativize(item.path)).getParent();
                }
            }
        }
        return instanceDir.resolve("mods");
    }

    private static void download(ModrinthFileVersion version, Path folder) throws IOException {
        if (version.fileName.contains("/") || version.fileName.contains("\\") || version.fileName.startsWith(".")) {
            throw new IOException("Refusing a strange file name: " + version.fileName);
        }
        Path file = folder.resolve(version.fileName);
        HttpURLConnection connection = AllowedConnections.open(version.url, c -> {
            c.setRequestProperty("User-Agent", USER_AGENT);
            c.setConnectTimeout(20000);
            c.setReadTimeout(60000);
        });
        if (connection.getResponseCode() / 100 != 2) {
            throw new IOException("Downloading " + version.url + " failed with HTTP " + connection.getResponseCode());
        }
        try (InputStream in = connection.getInputStream()) {
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
        }

        boolean checked = false;
        if (version.sha512 != null) {
            checked = true;
            if (!version.sha512.equalsIgnoreCase(hash(file, "SHA-512"))) {
                throw new IOException("Downloaded " + version.fileName + " is damaged (checksum mismatch)");
            }
        }
        if (version.sha1 != null) {
            checked = true;
            if (!version.sha1.equalsIgnoreCase(hash(file, "SHA-1"))) {
                throw new IOException("Downloaded " + version.fileName + " is damaged (checksum mismatch)");
            }
        }
        if (!checked) {
            throw new IOException(version.fileName + " has no checksum to check it against");
        }
    }

    static String hash(Path file, String algorithm) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance(algorithm);
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Copies the instance for the test. Big files that the game only reads (jars and zips) are hard links.
     */
    static void copyInstance(Path from, Path to) throws IOException {
        Files.createDirectories(to);
        Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Path relative = from.relativize(dir);
                if (relative.getNameCount() == 1 && NOT_COPIED.contains(relative.toString())) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                Files.createDirectories(to.resolve(relative.toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Path target = to.resolve(from.relativize(file).toString());
                String name = file.getFileName().toString().toLowerCase(Locale.ENGLISH);
                if (attrs.isRegularFile() && (name.endsWith(".jar") || name.endsWith(".zip"))) {
                    try {
                        Files.createLink(target, file);
                        return FileVisitResult.CONTINUE;
                    } catch (IOException | UnsupportedOperationException e) {
                        // other drive: copy
                    }
                }
                if (attrs.isRegularFile()) {
                    Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /**
     * Copies the world played last into the test copy, so the test can play it (Minecraft 1.20 and newer can open a
     * world straight from the launcher).
     *
     * @return the world's folder name, or null to test the title screen only
     */
    static String copyNewestWorld(Path instanceDir, Path staging, String minecraftVersion) throws IOException {
        if (!supportsQuickPlay(minecraftVersion)) {
            return null;
        }
        Path saves = instanceDir.resolve("saves");
        if (!Files.isDirectory(saves)) {
            return null;
        }
        Path newest = null;
        long newestTime = Long.MIN_VALUE;
        try (DirectoryStream<Path> worlds = Files.newDirectoryStream(saves)) {
            for (Path world : worlds) {
                Path level = world.resolve("level.dat");
                if (Files.isRegularFile(level) && Files.getLastModifiedTime(level).toMillis() > newestTime) {
                    newest = world;
                    newestTime = Files.getLastModifiedTime(level).toMillis();
                }
            }
        }
        if (newest == null || size(newest) > MAX_WORLD_BYTES) {
            return null;
        }
        final Path world = newest;
        final Path target = staging.resolve("saves").resolve(world.getFileName().toString());
        Files.walkFileTree(world, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(target.resolve(world.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (attrs.isRegularFile() && !file.getFileName().toString().equals("session.lock")) {
                    Files.copy(file, target.resolve(world.relativize(file).toString()),
                            StandardCopyOption.REPLACE_EXISTING);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return world.getFileName().toString();
    }

    /**
     * @return if the version has quick play (--quickPlaySingleplayer): 1.20 and newer, and the year-numbered ones
     */
    static boolean supportsQuickPlay(String minecraftVersion) {
        String[] parts = minecraftVersion.split("[.-]");
        try {
            int major = Integer.parseInt(parts[0]);
            if (major > 1) {
                return true;
            }
            return parts.length > 1 && Integer.parseInt(parts[1]) >= 20;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static long size(Path dir) throws IOException {
        final long[] total = new long[1];
        Files.walkFileTree(dir, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                total[0] += attrs.size();
                return FileVisitResult.CONTINUE;
            }
        });
        return total[0];
    }

    Path pendingDir(Path instanceDir) {
        return home.resolve("pending").resolve(instanceDir.getFileName().toString());
    }

    // ---- putting tested updates in ----

    private void applyPendingLocked() throws IOException {
        Path pendingRoot = home.resolve("pending");
        if (!Files.isDirectory(pendingRoot)) {
            return;
        }
        if (!launcherStarting && launcherIsOpen()) {
            out.accept("The launcher is open, so tested updates wait until it's closed (or it puts them in itself)");
            return;
        }

        List<Path> dirs = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(pendingRoot)) {
            for (Path dir : stream) {
                dirs.add(dir);
            }
        }
        for (Path dir : dirs) {
            Path planFile = dir.resolve("plan.json");
            if (!Files.isRegularFile(planFile)) {
                PrismSmokeTest.deleteTreeQuietly(dir);
                continue;
            }
            Pending pending;
            try (Reader reader = Files.newBufferedReader(planFile, StandardCharsets.UTF_8)) {
                pending = GSON.fromJson(reader, Pending.class);
            } catch (RuntimeException e) {
                PrismSmokeTest.deleteTreeQuietly(dir);
                continue;
            }
            try {
                applyOne(dir, pending);
            } catch (Exception e) {
                out.accept(pending.instanceName + ": couldn't put the updates in: " + e);
            }
        }
    }

    private void applyOne(Path dir, Pending pending) throws IOException {
        Path instanceDir = Paths.get(pending.instanceDir);
        if (!Files.isRegularFile(instanceDir.resolve("instance.json"))) {
            PrismSmokeTest.deleteTreeQuietly(dir);
            return;
        }

        InstanceSnapshot instance = InstanceSnapshot.read(instanceDir);
        Map<String, String> now = new LinkedHashMap<>();
        for (ContentItem item : instance.items) {
            now.put(item.type + "/" + item.file, item.sha1);
        }
        if (!now.equals(pending.baseFiles) || !instance.minecraftVersion.equals(pending.fromMinecraft)) {
            out.accept(instance.name + ": changed since the updates were tested; they'll be tested again");
            PrismSmokeTest.deleteTreeQuietly(dir);
            return;
        }
        if (inUse(instanceDir)) {
            out.accept(instance.name + " is being played; its updates go in next time");
            return;
        }

        out.accept("## Updating " + instance.name);
        Path backup = home.resolve("backups").resolve(instanceDir.getFileName().toString())
                .resolve(new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ENGLISH).format(new Date()));
        Files.createDirectories(backup);
        Files.copy(instanceDir.resolve("instance.json"), backup.resolve("instance.json"),
                StandardCopyOption.REPLACE_EXISTING);

        JsonObject json;
        try (Reader reader = Files.newBufferedReader(instanceDir.resolve("instance.json"), StandardCharsets.UTF_8)) {
            json = JsonParser.parseReader(reader).getAsJsonObject();
        }
        JsonObject launcher = json.getAsJsonObject("launcher");
        if (!launcher.has("mods") || !launcher.get("mods").isJsonArray()) {
            launcher.add("mods", new JsonArray());
        }
        JsonArray mods = launcher.getAsJsonArray("mods");

        for (Change change : pending.changes) {
            Path folder = folderFor(instanceDir, instance, change);
            if (change.oldFile != null) {
                Path old = folder.resolve(change.oldFile);
                if (Files.exists(old)) {
                    Files.move(old, backup.resolve(change.oldFile), StandardCopyOption.REPLACE_EXISTING);
                }
            }
            Files.createDirectories(folder);
            Files.move(dir.resolve("files").resolve(change.newFile), folder.resolve(change.newFile),
                    StandardCopyOption.REPLACE_EXISTING);
            updateModEntry(mods, change);
            out.accept((change.oldFile == null ? "Added " : "Updated " + change.oldFile + " to ") + change.newFile);
        }

        if (!pending.fromMinecraft.equals(pending.toMinecraft)) {
            // Prism Launcher downloads the new version when it starts it; the launcher only needs to know it
            json.addProperty("id", pending.toMinecraft);
            if (pending.newLoaderVersion != null && launcher.has("loaderVersion")
                    && launcher.get("loaderVersion").isJsonObject()) {
                JsonObject loader = launcher.getAsJsonObject("loaderVersion");
                loader.addProperty("version", pending.newLoaderVersion);
                loader.addProperty("rawVersion", pending.newLoaderVersion);
            }
            out.accept(instance.name + " moved to Minecraft " + pending.toMinecraft);
        }

        Path temp = instanceDir.resolve("instance.json.mcos-updater");
        Files.write(temp, GSON.toJson(json).getBytes(StandardCharsets.UTF_8));
        Files.move(temp, instanceDir.resolve("instance.json"), StandardCopyOption.REPLACE_EXISTING);
        PrismSmokeTest.deleteTreeQuietly(dir);

        int modCount = 0;
        for (Change change : pending.changes) {
            if ("mods".equals(change.type)) {
                modCount++;
            }
        }
        summary.add(instance.name + (pending.fromMinecraft.equals(pending.toMinecraft) ? ""
                : " moved to Minecraft " + pending.toMinecraft + ",") + " " + pending.changes.size()
                + (pending.changes.size() == 1 ? " file" : " files") + " updated (" + modCount + " mods), tested: "
                + pending.tested);

        // keep Prism's copy in step (a new Minecraft version changes its mmc-pack.json)
        PrismInstall prism = PrismInstall.find();
        if (prism != null && Files.isDirectory(prism.instancesDir().resolve(PrismBridge.prismId(instanceDir)))) {
            try {
                PrismBridge.mirror(prism, PrismBridge.spec(InstanceSnapshot.read(instanceDir)));
            } catch (IOException e) {
                out.accept("Couldn't update Prism Launcher's copy of " + instance.name + ": " + e.getMessage());
            }
        }
        pruneBackups(backup.getParent());
    }

    private static void updateModEntry(JsonArray mods, Change change) {
        if (change.oldFile != null) {
            for (JsonElement element : mods) {
                JsonObject mod = element.getAsJsonObject();
                if (mod.has("file") && change.oldFile.equals(mod.get("file").getAsString()) && mod.has("type")
                        && change.type.equals(mod.get("type").getAsString())) {
                    mod.addProperty("file", change.newFile);
                    mod.addProperty("version", change.versionNumber);
                    if (change.mcosRepo != null) {
                        mod.addProperty("mcosRepo", change.mcosRepo);
                        mod.addProperty("mcosVersion", change.mcosVersion);
                    }
                    // the saved Modrinth details are of the old version
                    mod.remove("modrinthVersion");
                    return;
                }
            }
        }
        JsonObject mod = new JsonObject();
        String name = change.newFile.endsWith(".jar") ? change.newFile.substring(0, change.newFile.length() - 4)
                : change.newFile;
        mod.addProperty("name", name);
        mod.addProperty("version", change.versionNumber);
        mod.addProperty("optional", false);
        mod.addProperty("file", change.newFile);
        mod.addProperty("type", change.type);
        mod.addProperty("description", "Added by the MC OS Minecraft updater");
        mod.addProperty("disabled", false);
        mod.addProperty("userAdded", true);
        mod.addProperty("wasSelected", true);
        mod.addProperty("skipped", false);
        if (change.mcosRepo != null) {
            mod.addProperty("mcosRepo", change.mcosRepo);
            mod.addProperty("mcosVersion", change.mcosVersion);
        }
        mods.add(mod);
    }

    private static void pruneBackups(Path dir) throws IOException {
        List<Path> backups = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path backup : stream) {
                backups.add(backup);
            }
        }
        Collections.sort(backups);
        for (int i = 0; i < backups.size() - BACKUPS_KEPT; i++) {
            PrismSmokeTest.deleteTreeQuietly(backups.get(i));
        }
    }

    /**
     * @return if the launcher's window is open (it keeps instances in memory and would overwrite instance.json)
     */
    boolean launcherIsOpen() {
        Path ipc = workingDir.resolve("configs").resolve(LauncherIpc.FILE);
        if (!Files.isRegularFile(ipc)) {
            return false;
        }
        try (Reader reader = Files.newBufferedReader(ipc, StandardCharsets.UTF_8)) {
            long pid = JsonParser.parseReader(reader).getAsJsonObject().get("pid").getAsLong();
            return pid > 0 && Files.exists(Paths.get("/proc", String.valueOf(pid)));
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * @return if a program (the game) is running in the instance's folder
     */
    static boolean inUse(Path instanceDir) {
        Path proc = Paths.get("/proc");
        if (!Files.isDirectory(proc)) {
            return false;
        }
        Path real;
        try {
            real = instanceDir.toRealPath();
        } catch (IOException e) {
            return false;
        }
        try (DirectoryStream<Path> processes = Files.newDirectoryStream(proc, "[0-9]*")) {
            for (Path process : processes) {
                try {
                    if (Files.readSymbolicLink(process.resolve("cwd")).startsWith(real)) {
                        return true;
                    }
                } catch (IOException | UnsupportedOperationException | SecurityException e) {
                    // not ours, or gone
                }
            }
        } catch (IOException e) {
            return false;
        }
        return false;
    }
}
