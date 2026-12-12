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
package com.atlauncher.gui.tabs;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Collectors;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

import org.mini2Dx.gettext.GetText;

import com.atlauncher.FileSystem;
import com.atlauncher.builders.HTMLBuilder;
import com.atlauncher.constants.UIConstants;
import com.atlauncher.data.Pack;
import com.atlauncher.data.PackVersion;
import com.atlauncher.data.installables.Installable;
import com.atlauncher.data.installables.ModrinthManifestInstallable;
import com.atlauncher.data.minecraft.VersionManifestVersion;
import com.atlauncher.data.minecraft.VersionManifestVersionType;
import com.atlauncher.data.modrinth.pack.ModrinthModpackManifest;
import com.atlauncher.easypacks.EasyPackException;
import com.atlauncher.easypacks.EasyPackList;
import com.atlauncher.easypacks.EasyPackLists;
import com.atlauncher.easypacks.EasyPackResolver;
import com.atlauncher.easypacks.ModrinthEasyPackSource;
import com.atlauncher.gui.components.ConsoleNavigation;
import com.atlauncher.managers.AccountManager;
import com.atlauncher.managers.DialogManager;
import com.atlauncher.managers.InstanceManager;
import com.atlauncher.managers.LogManager;
import com.atlauncher.managers.MinecraftManager;
import com.atlauncher.App;

/**
 * Easy setup: the person says what they like to do, and gets a ready made pack for the newest Minecraft version
 * all of its mods support. Packs come from easy-packs/packs.json.
 */
public class EasySetupPanel extends JPanel {
    private static final String CATEGORIES = "categories";
    private static final String WORKING = "working";
    private static final String READY = "ready";
    private static final String PROBLEM = "problem";

    private final Runnable back;
    private final CardLayout cards = new CardLayout();

    private final JPanel categoryButtons = new JPanel(new GridLayout(0, 2, 24, 24));
    private final JLabel workingLabel = new JLabel("", SwingConstants.CENTER);
    private final JLabel readyTitle = new JLabel("", SwingConstants.CENTER);
    private final JComboBox<String> versionBox = new JComboBox<>();
    private final JLabel packLabel = new JLabel();
    private final JTextField nameField = new JTextField(24);
    private final JButton installButton = new JButton(GetText.tr("Install"));
    private final JLabel problemLabel = new JLabel("", SwingConstants.CENTER);
    private final JButton problemRetry = new JButton(GetText.tr("Try Again"));

    private EasyPackList list;
    private EasyPackList.Category category;
    private EasyPackResolver resolver;
    private LinkedHashMap<String, List<EasyPackList.EasyPack>> options;
    private boolean updatingVersions = false;
    private Runnable retry;

    public EasySetupPanel(Runnable back) {
        super();
        this.back = back;
        setLayout(cards);

        add(categoriesScreen(), CATEGORIES);
        add(workingScreen(), WORKING);
        add(readyScreen(), READY);
        add(problemScreen(), PROBLEM);

        ConsoleNavigation.install(this, this::goBack);
    }

    /** Opens the first step, fetching the pack list again so changes to it show up. */
    public void start() {
        showWorking(GetText.tr("Getting the list of packs..."));
        new Thread(() -> {
            EasyPackList loaded = EasyPackLists.load();
            SwingUtilities.invokeLater(() -> {
                list = loaded;
                // a new resolver each time, so mods that got new releases are picked up
                resolver = new EasyPackResolver(new ModrinthEasyPackSource());
                showCategories();
            });
        }, "EasySetupLoadPacks").start();
    }

    private void goBack() {
        String showing = currentCard;
        if (READY.equals(showing) || PROBLEM.equals(showing)) {
            showCategories();
        } else if (CATEGORIES.equals(showing)) {
            back.run();
        }
    }

    private String currentCard = CATEGORIES;

    private void show(String card) {
        currentCard = card;
        cards.show(this, card);
    }

    private static JLabel title(String text) {
        JLabel label = new JLabel(text, SwingConstants.CENTER);
        label.setFont(ConsoleNavigation.bigBoldFont(28f));
        return label;
    }

    private static JButton bigButton(String text) {
        JButton button = new JButton(text);
        button.setFont(ConsoleNavigation.bigFont(20f));
        button.setMargin(new Insets(16, 32, 16, 32));
        return button;
    }

    private JButton backButton() {
        JButton button = bigButton(GetText.tr("Back"));
        button.addActionListener(e -> goBack());
        return button;
    }

    private static JPanel centered(JPanel content) {
        JPanel wrapper = new JPanel(new GridBagLayout());
        wrapper.add(content);
        return wrapper;
    }

    private JPanel categoriesScreen() {
        JPanel content = new JPanel(new BorderLayout(0, 32));
        content.add(title(GetText.tr("What do you like to do?")), BorderLayout.NORTH);
        content.add(categoryButtons, BorderLayout.CENTER);
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.CENTER));
        bottom.add(backButton());
        content.add(bottom, BorderLayout.SOUTH);
        return centered(content);
    }

    private JPanel workingScreen() {
        JPanel content = new JPanel(new BorderLayout());
        workingLabel.setFont(ConsoleNavigation.bigFont(22f));
        content.add(workingLabel, BorderLayout.CENTER);
        return centered(content);
    }

    private JPanel readyScreen() {
        JPanel content = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.gridwidth = 2;
        gbc.insets = new Insets(8, 8, 24, 8);
        readyTitle.setFont(ConsoleNavigation.bigBoldFont(28f));
        content.add(readyTitle, gbc);

        gbc.gridwidth = 1;
        gbc.insets = new Insets(8, 8, 8, 8);
        gbc.gridy++;
        gbc.anchor = GridBagConstraints.EAST;
        JLabel versionLabel = new JLabel(GetText.tr("Minecraft Version") + ":");
        versionLabel.setFont(ConsoleNavigation.bigFont(18f));
        content.add(versionLabel, gbc);
        gbc.gridx = 1;
        gbc.anchor = GridBagConstraints.WEST;
        versionBox.setFont(ConsoleNavigation.bigFont(18f));
        versionBox.setPreferredSize(new Dimension(320, 44));
        versionBox.addActionListener(e -> {
            if (!updatingVersions) {
                showPackForVersion();
            }
        });
        content.add(versionBox, gbc);

        gbc.gridx = 0;
        gbc.gridy++;
        gbc.anchor = GridBagConstraints.NORTHEAST;
        JLabel packTitle = new JLabel(GetText.tr("Pack") + ":");
        packTitle.setFont(ConsoleNavigation.bigFont(18f));
        content.add(packTitle, gbc);
        gbc.gridx = 1;
        gbc.anchor = GridBagConstraints.WEST;
        packLabel.setFont(ConsoleNavigation.bigFont(18f));
        content.add(packLabel, gbc);

        gbc.gridx = 0;
        gbc.gridy++;
        gbc.anchor = GridBagConstraints.EAST;
        JLabel nameLabel = new JLabel(GetText.tr("Name") + ":");
        nameLabel.setFont(ConsoleNavigation.bigFont(18f));
        content.add(nameLabel, gbc);
        gbc.gridx = 1;
        gbc.anchor = GridBagConstraints.WEST;
        nameField.setFont(ConsoleNavigation.bigFont(18f));
        content.add(nameField, gbc);

        gbc.gridx = 0;
        gbc.gridy++;
        gbc.gridwidth = 2;
        gbc.anchor = GridBagConstraints.CENTER;
        gbc.insets = new Insets(32, 8, 8, 8);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 24, 0));
        installButton.setFont(ConsoleNavigation.bigBoldFont(22f));
        installButton.setMargin(new Insets(16, 48, 16, 48));
        installButton.addActionListener(e -> install());
        nameField.addActionListener(e -> install());
        buttons.add(backButton());
        buttons.add(installButton);
        content.add(buttons, gbc);
        return centered(content);
    }

    private JPanel problemScreen() {
        JPanel content = new JPanel(new BorderLayout(0, 32));
        problemLabel.setFont(ConsoleNavigation.bigFont(20f));
        content.add(problemLabel, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 24, 0));
        problemRetry.setFont(ConsoleNavigation.bigFont(20f));
        problemRetry.setMargin(new Insets(16, 32, 16, 32));
        problemRetry.addActionListener(e -> {
            if (retry != null) {
                retry.run();
            }
        });
        buttons.add(backButton());
        buttons.add(problemRetry);
        content.add(buttons, BorderLayout.SOUTH);
        return centered(content);
    }

    private void showWorking(String text) {
        workingLabel.setText(text);
        show(WORKING);
    }

    private void showProblem(String text, Runnable retry) {
        this.retry = retry;
        problemLabel.setText(new HTMLBuilder().center().text(text).build());
        problemRetry.setVisible(retry != null);
        show(PROBLEM);
        (retry != null ? problemRetry : problemLabel).requestFocusInWindow();
    }

    private void showCategories() {
        categoryButtons.removeAll();
        JButton first = null;
        for (EasyPackList.Category c : list.categories) {
            if (list.packsIn(c.id).isEmpty()) {
                continue;
            }
            JButton button = bigButton(new HTMLBuilder().center()
                    .text("<b>" + c.name + "</b>" + (c.description == null ? "" : "<br/>" + c.description))
                    .build());
            button.setPreferredSize(new Dimension(340, 120));
            button.addActionListener(e -> chooseCategory(c));
            categoryButtons.add(button);
            if (first == null) {
                first = button;
            }
        }
        categoryButtons.revalidate();
        categoryButtons.repaint();

        if (first == null) {
            showProblem(GetText.tr("There are no packs to choose from right now."), this::start);
            return;
        }
        show(CATEGORIES);
        first.requestFocusInWindow();
    }

    private static List<String> installableMinecraftVersions() {
        return MinecraftManager.getFilteredMinecraftVersions(VersionManifestVersionType.RELEASE).stream()
                .map(v -> v.id).collect(Collectors.toList());
    }

    private void chooseCategory(EasyPackList.Category chosen) {
        category = chosen;
        showWorking(GetText.tr("Finding the best pack..."));
        List<EasyPackList.EasyPack> packs = list.packsIn(chosen.id);
        new Thread(() -> {
            try {
                LinkedHashMap<String, List<EasyPackList.EasyPack>> found = resolver.options(packs,
                        installableMinecraftVersions());
                SwingUtilities.invokeLater(() -> showOptions(found));
            } catch (Exception e) {
                LogManager.logStackTrace("Couldn't check the easy setup packs", e);
                SwingUtilities.invokeLater(() -> showProblem(
                        GetText.tr("Couldn't reach Modrinth to check the mods.<br/>Check the internet connection."),
                        () -> chooseCategory(chosen)));
            }
        }, "EasySetupResolve").start();
    }

    private void showOptions(LinkedHashMap<String, List<EasyPackList.EasyPack>> found) {
        options = found;
        EasyPackResolver.Choice automatic = resolver.automatic(found);
        if (automatic == null) {
            showProblem(GetText.tr("None of the {0} packs work on any Minecraft version right now.", category.name),
                    null);
            return;
        }

        readyTitle.setText(category.name);
        updatingVersions = true;
        versionBox.removeAllItems();
        for (String version : found.keySet()) {
            versionBox.addItem(version);
        }
        versionBox.setSelectedItem(automatic.minecraftVersion);
        updatingVersions = false;
        showPackForVersion();
        show(READY);
        installButton.requestFocusInWindow();
    }

    private String selectedVersion() {
        return (String) versionBox.getSelectedItem();
    }

    private void showPackForVersion() {
        String version = selectedVersion();
        if (version == null || options == null || !options.containsKey(version)) {
            return;
        }
        EasyPackList.EasyPack pack = options.get(version).get(0);
        packLabel.setText(new HTMLBuilder()
                .text("<b>" + pack + "</b>" + (pack.description == null ? "" : "<br/>" + pack.description))
                .build());
        nameField.setText(freeName(category.name + " " + version));
    }

    private static String freeName(String wanted) {
        String name = wanted;
        for (int i = 2; InstanceManager.isInstance(name); i++) {
            name = wanted + " (" + i + ")";
        }
        return name;
    }

    private boolean hasAccount() {
        if (AccountManager.getSelectedAccount() != null) {
            return true;
        }
        DialogManager.okDialog().setTitle(GetText.tr("No Account Selected"))
                .setContent(GetText.tr("Cannot create instance as you have no account selected."))
                .setType(DialogManager.ERROR).show();
        if (AccountManager.getAccounts().isEmpty()) {
            App.navigate(UIConstants.LAUNCHER_ACCOUNTS_TAB);
        }
        return false;
    }

    private void install() {
        String version = selectedVersion();
        String name = nameField.getText().trim();
        if (version == null || !options.containsKey(version) || !hasAccount()) {
            return;
        }

        List<EasyPackList.EasyPack> packs = new ArrayList<>(options.get(version));
        showWorking(GetText.tr("Getting the mods ready..."));
        new Thread(() -> {
            EasyPackList.EasyPack used = null;
            ModrinthModpackManifest manifest = null;
            String lastProblem = null;
            // best priority first; if one can't be set up (say a mod it needs is missing), try the next
            for (EasyPackList.EasyPack pack : packs) {
                try {
                    manifest = resolver.buildManifest(pack, version);
                    used = pack;
                    break;
                } catch (EasyPackException e) {
                    LogManager.warn("Easy setup: can't use " + pack.id + " on " + version + ": " + e.getMessage());
                    lastProblem = e.getMessage();
                } catch (Exception e) {
                    LogManager.logStackTrace("Easy setup: can't use " + pack.id + " on " + version, e);
                    lastProblem = GetText.tr("Couldn't reach Modrinth to get the mods.");
                }
            }

            final EasyPackList.EasyPack finalPack = used;
            final ModrinthModpackManifest finalManifest = manifest;
            final String problem = lastProblem;
            SwingUtilities.invokeLater(() -> {
                if (finalManifest == null) {
                    showProblem(problem == null ? GetText.tr("This pack can't be set up right now.") : problem,
                            this::install);
                    return;
                }
                startInstall(finalPack, version, finalManifest, name);
            });
        }, "EasySetupInstall").start();
    }

    private void startInstall(EasyPackList.EasyPack easyPack, String minecraftVersion,
            ModrinthModpackManifest manifest, String name) {
        try {
            VersionManifestVersion minecraft = MinecraftManager.getMinecraftVersion(minecraftVersion);

            Pack pack = new Pack();
            pack.name = manifest.name;
            pack.description = easyPack.description;
            // no upstream modpack to update from: this lets the MC OS updater move it to newer Minecraft
            // versions like a vanilla instance once all its mods support them
            pack.vanillaInstance = true;

            PackVersion packVersion = new PackVersion();
            packVersion.version = minecraftVersion;
            packVersion.minecraftVersion = minecraft;

            Path emptyOverrides = Files.createTempDirectory(createTempParent(), "easypack");

            Installable installable = new ModrinthManifestInstallable(pack, packVersion, null);
            installable.modrinthManifest = manifest;
            installable.modrinthExtractedPath = emptyOverrides;
            installable.instanceName = name;
            installable.isReinstall = false;
            installable.isServer = false;
            installable.showModsChooser = false;

            show(CATEGORIES);
            boolean success = installable.startInstall();
            if (success) {
                App.navigate(UIConstants.LAUNCHER_INSTANCES_TAB);
            } else {
                showPackForVersion();
                show(READY);
            }
        } catch (Exception e) {
            LogManager.logStackTrace("Easy setup install failed", e);
            showProblem(GetText.tr("This pack can't be set up right now."), null);
        }
    }

    private static Path createTempParent() throws java.io.IOException {
        Files.createDirectories(FileSystem.TEMP);
        return FileSystem.TEMP;
    }
}
