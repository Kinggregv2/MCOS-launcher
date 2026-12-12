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
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.KeyEvent;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

import org.mini2Dx.gettext.GetText;

import com.atlauncher.builders.HTMLBuilder;
import com.atlauncher.gui.components.ConsoleNavigation;

/**
 * The Create Pack tab: first asks for Easy setup (pick what you like to do, get a ready made pack) or Advanced setup
 * (the full instance creation screen).
 */
public class CreatePackChooserTab extends JPanel implements Tab {
    private static final String CHOOSE = "choose";
    private static final String EASY = "easy";
    private static final String ADVANCED = "advanced";

    private final CardLayout cards = new CardLayout();
    private final EasySetupPanel easySetup = new EasySetupPanel(this::showChoice);
    private final CreatePackTab advancedSetup = new CreatePackTab();
    private JButton easyButton;

    public CreatePackChooserTab() {
        super();
        setName("createPackChooserPanel");
        setLayout(cards);

        add(choiceScreen(), CHOOSE);
        add(easySetup, EASY);
        add(advancedScreen(), ADVANCED);
        cards.show(this, CHOOSE);
    }

    private JPanel choiceScreen() {
        JPanel content = new JPanel(new BorderLayout(0, 32));
        JLabel title = new JLabel(GetText.tr("Create Pack"), SwingConstants.CENTER);
        title.setFont(ConsoleNavigation.bigBoldFont(30f));
        content.add(title, BorderLayout.NORTH);

        JPanel buttons = new JPanel(new GridLayout(1, 2, 32, 0));
        easyButton = choiceButton(GetText.tr("Easy Setup"),
                GetText.tr("Pick what you like to do and get<br/>a ready made pack. No modding needed."));
        easyButton.setName("easySetupButton");
        easyButton.addActionListener(e -> showEasy());
        buttons.add(easyButton);

        JButton advancedButton = choiceButton(GetText.tr("Advanced Setup"),
                GetText.tr("Choose the Minecraft version,<br/>mod loader and everything else yourself."));
        advancedButton.setName("advancedSetupButton");
        advancedButton.addActionListener(e -> showAdvanced());
        buttons.add(advancedButton);
        content.add(buttons, BorderLayout.CENTER);

        JPanel screen = new JPanel(new GridBagLayout());
        screen.add(content);
        ConsoleNavigation.install(screen, null);
        return screen;
    }

    private static JButton choiceButton(String name, String description) {
        JButton button = new JButton(new HTMLBuilder().center()
                .text("<span style='font-size: 1.4em'><b>" + name + "</b></span><br/><br/>" + description).build());
        button.setFont(ConsoleNavigation.bigFont(18f));
        button.setMargin(new Insets(24, 32, 24, 32));
        button.setPreferredSize(new Dimension(380, 200));
        return button;
    }

    private JPanel advancedScreen() {
        JPanel screen = new JPanel(new BorderLayout());
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        JButton back = new JButton(GetText.tr("Back"));
        back.setFont(ConsoleNavigation.bigFont(16f));
        back.addActionListener(e -> showChoice());
        top.add(back);
        screen.add(top, BorderLayout.NORTH);
        screen.add(advancedSetup, BorderLayout.CENTER);

        screen.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "mcosBack");
        screen.getActionMap().put("mcosBack", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                showChoice();
            }
        });
        return screen;
    }

    private void showChoice() {
        cards.show(this, CHOOSE);
        SwingUtilities.invokeLater(() -> easyButton.requestFocusInWindow());
    }

    private void showEasy() {
        cards.show(this, EASY);
        easySetup.start();
    }

    private void showAdvanced() {
        cards.show(this, ADVANCED);
    }

    @Override
    public String getTitle() {
        return GetText.tr("Create Pack");
    }

    @Override
    public String getAnalyticsScreenViewName() {
        return "Create Pack";
    }
}
