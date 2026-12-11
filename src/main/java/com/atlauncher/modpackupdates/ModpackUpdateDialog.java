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

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.List;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

import org.mini2Dx.gettext.GetText;

import com.atlauncher.App;
import com.atlauncher.data.Instance;

/**
 * Window showing modpack updates as they happen.
 */
public class ModpackUpdateDialog extends JDialog {
    private final JLabel status = new JLabel(GetText.tr("Checking for modpack updates..."));
    private final JTextArea log = new JTextArea(14, 70);
    private final JProgressBar progress = new JProgressBar();
    private final JButton closeButton = new JButton(GetText.tr("Close"));

    private ModpackUpdateDialog() {
        super(App.launcher.getParent(), GetText.tr("Modpack Updates"), ModalityType.MODELESS);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setLayout(new BorderLayout(0, 8));
        getRootPane().setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        status.setFont(status.getFont().deriveFont(Font.BOLD));
        progress.setIndeterminate(true);
        JPanel top = new JPanel(new BorderLayout(0, 6));
        top.add(status, BorderLayout.NORTH);
        top.add(progress, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);

        log.setEditable(false);
        log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        add(new JScrollPane(log), BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        closeButton.setEnabled(false);
        closeButton.addActionListener(e -> dispose());
        buttons.add(closeButton);
        add(buttons, BorderLayout.SOUTH);

        pack();
        setLocationRelativeTo(App.launcher.getParent());
    }

    private void line(String text) {
        SwingUtilities.invokeLater(() -> {
            if (text.startsWith("## ")) {
                status.setText(text.substring(3));
            } else {
                log.append(text + "\n");
                log.setCaretPosition(log.getDocument().getLength());
            }
        });
    }

    private void finished(int failed) {
        SwingUtilities.invokeLater(() -> {
            progress.setIndeterminate(false);
            progress.setValue(progress.getMaximum());
            status.setText(failed == 0 ? GetText.tr("Modpacks are up to date")
                    : GetText.tr("Some modpacks couldn't be updated. See the details below."));
            closeButton.setEnabled(true);
            setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        });
    }

    /**
     * Updates the given modpacks in the background, showing the window.
     */
    public static void show(List<Instance> instances) {
        ModpackUpdateDialog dialog = new ModpackUpdateDialog();
        dialog.setVisible(true);
        new Thread(() -> dialog.finished(ModpackUpdateService.update(instances, dialog::line)),
                "Modpack updates").start();
    }

    /**
     * Updates every modpack that allows it, showing the window, and also passing each line to extra. Blocks until
     * done; must not be called on the Swing thread.
     *
     * @return how many modpacks failed to update
     */
    public static int updateAllAndWait(Consumer<String> extra) throws Exception {
        ModpackUpdateDialog[] dialog = new ModpackUpdateDialog[1];
        SwingUtilities.invokeAndWait(() -> {
            dialog[0] = new ModpackUpdateDialog();
            dialog[0].setVisible(true);
        });
        int failed = ModpackUpdateService.updateAll(line -> {
            dialog[0].line(line);
            extra.accept(line);
        });
        dialog[0].finished(failed);
        return failed;
    }
}
