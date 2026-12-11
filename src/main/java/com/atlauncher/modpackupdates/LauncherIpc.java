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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.Reader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.function.Consumer;

import com.atlauncher.managers.LogManager;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Lets other programs on this computer (MC-OS Update, through {@link ModpackUpdatesCli}) ask the running launcher to
 * update modpacks.
 *
 * The launcher listens on 127.0.0.1 and writes the port and a random token to configs/ipc.json, readable only by the
 * user. A client sends the token, then a command, and gets back progress lines and a final "@@ DONE n" line.
 */
public final class LauncherIpc {
    static final String FILE = "ipc.json";
    static final String COMMAND_UPDATE = "update-modpacks";
    static final String DONE = "@@ DONE ";

    private static ServerSocket server;
    private static Path file;

    private LauncherIpc() {
    }

    /**
     * Starts listening.
     *
     * @param configsDir where ipc.json is written
     * @param afterUpdate run after each update request (used to close a launcher that was only started for it)
     */
    public static synchronized void start(Path configsDir, Runnable afterUpdate) {
        if (server != null) {
            return;
        }

        try {
            byte[] tokenBytes = new byte[32];
            new SecureRandom().nextBytes(tokenBytes);
            StringBuilder token = new StringBuilder();
            for (byte b : tokenBytes) {
                token.append(String.format("%02x", b));
            }

            ServerSocket socket = new ServerSocket();
            socket.bind(new InetSocketAddress(InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 }), 0));

            JsonObject info = new JsonObject();
            info.addProperty("port", socket.getLocalPort());
            info.addProperty("token", token.toString());
            info.addProperty("pid", ProcessHandleCompat.pid());

            file = configsDir.resolve(FILE);
            writePrivate(file, info.toString());
            server = socket;

            Thread thread = new Thread(() -> acceptLoop(socket, token.toString(), afterUpdate), "Launcher IPC");
            thread.setDaemon(true);
            thread.start();

            Runtime.getRuntime().addShutdownHook(new Thread(LauncherIpc::stop));
        } catch (IOException e) {
            LogManager.logStackTrace("Couldn't start launcher IPC", e);
        }
    }

    public static synchronized void stop() {
        try {
            if (server != null) {
                server.close();
            }
            if (file != null) {
                Files.deleteIfExists(file);
            }
        } catch (IOException ignored) {
            // shutting down anyway
        }
        server = null;
    }

    private static void writePrivate(Path path, String content) throws IOException {
        Files.deleteIfExists(path);
        try {
            Files.createFile(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } catch (UnsupportedOperationException e) {
            Files.createFile(path);
        }
        Files.write(path, content.getBytes(StandardCharsets.UTF_8), StandardOpenOption.TRUNCATE_EXISTING);
    }

    private static void acceptLoop(ServerSocket socket, String token, Runnable afterUpdate) {
        while (!socket.isClosed()) {
            try (Socket client = socket.accept()) {
                client.setSoTimeout(10000);
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
                PrintWriter out = new PrintWriter(
                        new OutputStreamWriter(client.getOutputStream(), StandardCharsets.UTF_8), true);

                String sentToken = in.readLine();
                if (sentToken == null || !MessageDigest.isEqual(sentToken.getBytes(StandardCharsets.UTF_8),
                        token.getBytes(StandardCharsets.UTF_8))) {
                    continue;
                }

                String command = in.readLine();
                if (COMMAND_UPDATE.equals(command)) {
                    // updates can take a long time
                    client.setSoTimeout(0);
                    int failed;
                    try {
                        failed = ModpackUpdateDialog.updateAllAndWait(out::println);
                    } catch (Exception e) {
                        LogManager.logStackTrace("Modpack update failed", e);
                        out.println("Modpack update failed: " + e.getMessage());
                        failed = 1;
                    }
                    out.println(DONE + failed);
                    afterUpdate.run();
                } else {
                    out.println("unknown command");
                }
            } catch (IOException e) {
                if (!socket.isClosed()) {
                    LogManager.logStackTrace("Launcher IPC connection failed", e);
                }
            }
        }
    }

    /**
     * Client side: connects to a running launcher and runs a command, passing each line it sends back to out.
     *
     * @return the number from the DONE line, or -1 if no launcher is running
     */
    static int send(Path configsDir, String command, Consumer<String> out) {
        Path ipc = configsDir.resolve(FILE);
        if (!Files.exists(ipc)) {
            return -1;
        }

        try (Reader reader = Files.newBufferedReader(ipc, StandardCharsets.UTF_8)) {
            JsonObject info = JsonParser.parseReader(reader).getAsJsonObject();
            try (Socket socket = new Socket(InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 }),
                    info.get("port").getAsInt())) {
                PrintWriter writer = new PrintWriter(
                        new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
                writer.println(info.get("token").getAsString());
                writer.println(command);

                BufferedReader in = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                String line;
                while ((line = in.readLine()) != null) {
                    if (line.startsWith(DONE)) {
                        return Integer.parseInt(line.substring(DONE.length()).trim());
                    }
                    out.accept(line);
                }
                return 1;
            }
        } catch (Exception e) {
            // stale file from a launcher that crashed
            return -1;
        }
    }

    /**
     * Process id without needing Java 9's ProcessHandle (the launcher is built for Java 8).
     */
    private static final class ProcessHandleCompat {
        static long pid() {
            String name = java.lang.management.ManagementFactory.getRuntimeMXBean().getName();
            try {
                return Long.parseLong(name.substring(0, name.indexOf('@')));
            } catch (RuntimeException e) {
                return -1;
            }
        }
    }
}
