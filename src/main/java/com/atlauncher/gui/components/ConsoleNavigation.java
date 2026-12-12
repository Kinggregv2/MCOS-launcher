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
package com.atlauncher.gui.components;

import java.awt.Component;
import java.awt.Font;
import java.awt.KeyboardFocusManager;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;

import javax.swing.AbstractAction;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.KeyStroke;

import com.atlauncher.App;

/**
 * Makes a screen usable with a controller mapped to the keyboard (as in the MC OS console session): the arrow keys
 * move between controls, Enter presses the focused button and Escape goes back.
 */
public final class ConsoleNavigation {
    private ConsoleNavigation() {
    }

    public static Font bigFont(float size) {
        return App.THEME.getNormalFont().deriveFont(Font.PLAIN, size);
    }

    public static Font bigBoldFont(float size) {
        return App.THEME.getBoldFont().deriveFont(Font.BOLD, size);
    }

    /**
     * @param back what Escape does, or null
     */
    public static void install(JComponent screen, Runnable back) {
        bind(screen, KeyEvent.VK_DOWN, "mcosFocusNext", ConsoleNavigation::focusNext);
        bind(screen, KeyEvent.VK_RIGHT, "mcosFocusNext", ConsoleNavigation::focusNext);
        bind(screen, KeyEvent.VK_UP, "mcosFocusPrevious", ConsoleNavigation::focusPrevious);
        bind(screen, KeyEvent.VK_LEFT, "mcosFocusPrevious", ConsoleNavigation::focusPrevious);
        bind(screen, KeyEvent.VK_ENTER, "mcosPress", () -> {
            Component focused = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            if (focused instanceof AbstractButton && focused.isEnabled()) {
                ((AbstractButton) focused).doClick();
            }
        });
        if (back != null) {
            bind(screen, KeyEvent.VK_ESCAPE, "mcosBack", back);
        }
    }

    private static void focusNext() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().focusNextComponent();
    }

    private static void focusPrevious() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().focusPreviousComponent();
    }

    private static void bind(JComponent screen, int key, String name, Runnable action) {
        // controls that use these keys themselves (text fields, lists, drop downs) keep them
        screen.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(key, 0), name);
        screen.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }
}
