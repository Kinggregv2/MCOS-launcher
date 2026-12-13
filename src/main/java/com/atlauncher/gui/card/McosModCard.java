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
package com.atlauncher.gui.card;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.ActionListener;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.border.EmptyBorder;

import org.mini2Dx.gettext.GetText;

import com.atlauncher.App;
import com.atlauncher.data.ModManagement;
import com.atlauncher.data.mcos.McosMod;
import com.atlauncher.gui.borders.IconTitledBorder;
import com.atlauncher.utils.McosModsApi;
import com.atlauncher.utils.OS;
import com.atlauncher.utils.Utils;
import com.atlauncher.workers.BackgroundImageWorker;

/**
 * MC OS: a mod from the MCOperatingSystem GitHub organisation in the Add Mods dialog.
 */
public final class McosModCard extends JPanel {
    private final McosMod mod;
    private final ModManagement instanceOrServer;

    private final JButton addButton = new JButton(GetText.tr("Add"));
    private final JButton updateButton = new JButton(GetText.tr("Update"));
    private final JButton removeButton = new JButton(GetText.tr("Remove"));

    public McosModCard(final McosMod mod, final ModManagement instanceOrServer, ActionListener installAl,
            ActionListener removeAl) {
        setLayout(new BorderLayout());
        setPreferredSize(new Dimension(250, 180));

        this.mod = mod;
        this.instanceOrServer = instanceOrServer;

        JPanel summaryPanel = new JPanel(new BorderLayout());
        JTextArea summary = new JTextArea();
        summary.setText(mod.description == null ? "" : mod.description);
        summary.setBorder(BorderFactory.createEmptyBorder(0, 5, 5, 5));
        summary.setEditable(false);
        summary.setHighlighter(null);
        summary.setLineWrap(true);
        summary.setWrapStyleWord(true);

        JLabel icon = new JLabel(Utils.getIconImage("/assets/image/no-icon.png"));
        icon.setBorder(BorderFactory.createEmptyBorder(0, 5, 0, 5));
        icon.setVisible(false);

        summaryPanel.add(icon, BorderLayout.WEST);
        summaryPanel.add(summary, BorderLayout.CENTER);
        summaryPanel.setBorder(new EmptyBorder(0, 0, 10, 0));

        JPanel buttonsPanel = new JPanel(new FlowLayout());
        JButton viewButton = new JButton(GetText.tr("View"));

        buttonsPanel.add(addButton);
        buttonsPanel.add(updateButton);
        buttonsPanel.add(removeButton);
        buttonsPanel.add(viewButton);

        addButton.addActionListener(e -> {
            installAl.actionPerformed(e);
            updateInstalledStatus();
        });
        updateButton.addActionListener(e -> {
            installAl.actionPerformed(e);
            updateInstalledStatus();
        });
        removeButton.addActionListener(e -> {
            removeAl.actionPerformed(e);
            updateInstalledStatus();
        });
        viewButton.addActionListener(e -> OS.openWebBrowser(mod.url));

        add(summaryPanel, BorderLayout.CENTER);
        add(buttonsPanel, BorderLayout.SOUTH);

        if (mod.coverUrl != null && !mod.coverUrl.isEmpty()) {
            new BackgroundImageWorker(icon, mod.coverUrl, 60, 60).execute();
        }

        updateInstalledStatus();
    }

    private void updateInstalledStatus() {
        boolean installed = instanceOrServer != null && McosModsApi.isInstalled(instanceOrServer, mod);

        addButton.setVisible(!installed);
        updateButton.setVisible(installed && McosModsApi.hasUpdate(instanceOrServer, mod));
        removeButton.setVisible(installed);

        setBorder(new IconTitledBorder(mod.name, App.THEME.getBoldFont().deriveFont(12f),
                installed ? Utils.getIconImage(App.THEME.getResourcePath("image", "tick")) : null));
    }
}
