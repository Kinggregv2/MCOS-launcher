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
package com.atlauncher.gui.dialogs;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.imageio.ImageIO;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.filechooser.FileNameExtensionFilter;

import org.mini2Dx.gettext.GetText;

import com.atlauncher.App;
import com.atlauncher.FileSystem;
import com.atlauncher.builders.HTMLBuilder;
import com.atlauncher.data.MicrosoftAccount;
import com.atlauncher.gui.skineditor.SkinModel;
import com.atlauncher.gui.skineditor.SkinParts;
import com.atlauncher.gui.skineditor.SkinTexturePanel;
import com.atlauncher.gui.skineditor.SkinViewport;
import com.atlauncher.managers.DialogManager;
import com.atlauncher.managers.LogManager;
import com.atlauncher.network.Analytics;
import com.atlauncher.utils.FileUtils;
import com.atlauncher.utils.MojangAPIUtils;
import com.atlauncher.utils.Utils;

/**
 * Built in skin editor: paint on a 3D model or on the flat texture, then save it or upload it to the account.
 */
public class SkinEditorDialog extends JDialog {
    private enum Tool {
        PENCIL, ERASER, FILL, PICKER
    }

    private static final int MAX_RECENT_COLOURS = 16;
    private static final int[] STARTING_COLOURS = { 0xFF000000, 0xFFFFFFFF, 0xFF7F7F7F, 0xFFB4835F, 0xFFF0C7A3,
            0xFF6B4226, 0xFF3A2513, 0xFFD32F2F, 0xFFF57C00, 0xFFFBC02D, 0xFF388E3C, 0xFF00ACC1, 0xFF1976D2,
            0xFF7B1FA2, 0xFFE91E63, 0xFF2E2E2E };

    private final MicrosoftAccount account;
    private final SkinModel model = new SkinModel();
    private final List<Color> recentColours = new ArrayList<>();

    private SkinViewport viewport;
    private SkinTexturePanel texturePanel;
    private JPanel recentPanel;
    private JButton colourButton;
    private JButton undoButton;
    private JButton redoButton;
    private JComboBox<String> modelType;
    private JLabel status;
    private final Map<Tool, JToggleButton> toolButtons = new EnumMap<>(Tool.class);

    private Tool tool = Tool.PENCIL;
    private Color colour = new Color(0xFF1976D2, true);

    public SkinEditorDialog(MicrosoftAccount account) {
        this(account, App.launcher.getParent());
    }

    /**
     * @param account the account to load the skin from and upload it to, or null to just edit files
     */
    public SkinEditorDialog(MicrosoftAccount account, Window parent) {
        super(parent, GetText.tr("Skin Editor"), ModalityType.DOCUMENT_MODAL);
        this.account = account;

        Analytics.sendScreenView("Skin Editor Dialog");

        for (int argb : STARTING_COLOURS) {
            recentColours.add(new Color(argb, true));
        }

        setIconImage(Utils.getImage("/assets/image/icon.png"));
        setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        setLayout(new BorderLayout());

        loadStartingSkin();
        setupComponents();
        setupKeys();

        model.addListener(this::modelChanged);
        modelChanged();

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                close();
            }
        });

        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        setSize(Math.min(1150, screen.width - 40), Math.min(760, screen.height - 60));
        setMinimumSize(new Dimension(820, 600));
        setLocationRelativeTo(parent);
    }

    private void loadStartingSkin() {
        if (account != null) {
            File current = FileSystem.SKINS.resolve(account.getUUIDNoDashes() + ".png").toFile();
            if (current.exists()) {
                try {
                    model.load(current);
                    return;
                } catch (IOException e) {
                    LogManager.logStackTrace("Failed to load current skin into the skin editor", e);
                }
            }
        }

        loadDefault(false);
    }

    private void loadDefault(boolean slim) {
        try (InputStream is = Utils.getResourceInputStream(
                "/assets/image/skins/" + (slim ? "default-alex.png" : "default.png"))) {
            model.load(ImageIO.read(is), slim);
        } catch (IOException e) {
            LogManager.logStackTrace("Failed to load default skin into the skin editor", e);
            model.loadBlank(slim);
        }
    }

    private void setupComponents() {
        SkinViewport.PaintListener paintListener = new SkinViewport.PaintListener() {
            @Override
            public void strokeStarted(int x, int y, SkinParts.Face face) {
                if (tool == Tool.PICKER) {
                    int argb = model.getPixel(x, y);
                    if (!face.overlay) {
                        setColour(new Color(argb | 0xFF000000, true));
                    } else if ((argb >>> 24) != 0) {
                        setColour(new Color(argb, true));
                    }
                    selectTool(Tool.PENCIL);
                    return;
                }

                model.beginEdit();
                apply(x, y, face);
            }

            @Override
            public void strokeContinued(int x, int y, SkinParts.Face face) {
                if (tool == Tool.PENCIL || tool == Tool.ERASER) {
                    apply(x, y, face);
                }
            }

            @Override
            public void strokeEnded() {
                if (tool != Tool.PICKER) {
                    model.endEdit();
                    if (tool != Tool.ERASER) {
                        addRecentColour(colour);
                    }
                    modelChanged();
                }
            }

            @Override
            public void hoverChanged(int[] texel) {
                viewport.setHoverTexel(texel);
                texturePanel.setHoverTexel(texel);
                if (texel == null) {
                    status.setText(helpText());
                } else {
                    SkinParts.Face face = SkinParts.faceAt(texel[0], texel[1], model.isSlim());
                    status.setText(GetText.tr("Pixel {0}, {1}", texel[0], texel[1])
                            + (face == null ? "" : "  -  " + partName(face)));
                }
            }
        };

        viewport = new SkinViewport(model, paintListener);
        texturePanel = new SkinTexturePanel(model, paintListener);

        add(buildToolBar(), BorderLayout.NORTH);
        add(viewport, BorderLayout.CENTER);
        add(buildSidePanel(), BorderLayout.EAST);
        add(buildBottomPanel(), BorderLayout.SOUTH);
    }

    private JToolBar buildToolBar() {
        JToolBar toolBar = new JToolBar();
        toolBar.setFloatable(false);
        toolBar.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));

        ButtonGroup group = new ButtonGroup();
        addTool(toolBar, group, Tool.PENCIL, GetText.tr("Pencil"), GetText.tr("Paint single pixels (B)"));
        addTool(toolBar, group, Tool.ERASER, GetText.tr("Eraser"),
                GetText.tr("Clear pixels on the 2nd layer (E)"));
        addTool(toolBar, group, Tool.FILL, GetText.tr("Fill"),
                GetText.tr("Fill an area of the same colour on one side of a body part (G)"));
        addTool(toolBar, group, Tool.PICKER, GetText.tr("Pick Colour"),
                GetText.tr("Take the colour of a pixel (I)"));
        toolButtons.get(Tool.PENCIL).setSelected(true);

        toolBar.addSeparator(new Dimension(16, 0));

        colourButton = new JButton(GetText.tr("Colour"));
        colourButton.setIcon(new SwatchIcon(() -> colour, 18));
        colourButton.setToolTipText(GetText.tr("Choose the paint colour"));
        colourButton.addActionListener(e -> {
            Color chosen = JColorChooser.showDialog(this, GetText.tr("Choose Colour"), colour);
            if (chosen != null) {
                setColour(chosen);
                addRecentColour(chosen);
            }
        });
        toolBar.add(colourButton);
        toolBar.add(Box.createHorizontalStrut(8));

        recentPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        recentPanel.setOpaque(false);
        toolBar.add(recentPanel);
        rebuildRecentColours();

        toolBar.add(Box.createHorizontalGlue());

        undoButton = new JButton(GetText.tr("Undo"));
        undoButton.setToolTipText(GetText.tr("Undo (Ctrl+Z)"));
        undoButton.addActionListener(e -> model.undo());
        toolBar.add(undoButton);

        redoButton = new JButton(GetText.tr("Redo"));
        redoButton.setToolTipText(GetText.tr("Redo (Ctrl+Y)"));
        redoButton.addActionListener(e -> model.redo());
        toolBar.add(redoButton);

        return toolBar;
    }

    private void addTool(JToolBar toolBar, ButtonGroup group, Tool value, String label, String tooltip) {
        JToggleButton button = new JToggleButton(label);
        button.setToolTipText(tooltip);
        button.addActionListener(e -> tool = value);
        group.add(button);
        toolBar.add(button);
        toolButtons.put(value, button);
    }

    private JComponent buildSidePanel() {
        JPanel side = new JPanel();
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 12));

        JPanel layerPanel = section(GetText.tr("Paint On"));
        JRadioButton baseLayer = new JRadioButton(GetText.tr("Base layer"), true);
        JRadioButton overlayLayer = new JRadioButton(GetText.tr("2nd layer (hat, jacket, sleeves...)"));
        ButtonGroup layers = new ButtonGroup();
        layers.add(baseLayer);
        layers.add(overlayLayer);
        baseLayer.addActionListener(e -> viewport.setEditOverlay(false));
        overlayLayer.addActionListener(e -> viewport.setEditOverlay(true));
        layerPanel.add(baseLayer);
        layerPanel.add(overlayLayer);

        JCheckBox showOverlay = new JCheckBox(GetText.tr("Show 2nd layer"), true);
        showOverlay.addActionListener(e -> viewport.setShowOverlay(showOverlay.isSelected()));
        layerPanel.add(showOverlay);

        JCheckBox showGrid = new JCheckBox(GetText.tr("Show pixel grid"));
        showGrid.addActionListener(e -> viewport.setShowGrid(showGrid.isSelected()));
        layerPanel.add(showGrid);
        side.add(layerPanel);

        JPanel modelPanel = section(GetText.tr("Model"));
        modelType = new JComboBox<>(new String[] { GetText.tr("Classic (4px arms)"), GetText.tr("Slim (3px arms)") });
        modelType.setSelectedIndex(model.isSlim() ? 1 : 0);
        modelType.addActionListener(e -> model.setSlim(modelType.getSelectedIndex() == 1));
        modelType.setAlignmentX(Component.LEFT_ALIGNMENT);
        modelType.setMaximumSize(modelType.getPreferredSize());
        modelPanel.add(modelType);
        side.add(modelPanel);

        JPanel partsPanel = section(GetText.tr("Show Body Parts"));
        JPanel partsGrid = new JPanel(new java.awt.GridLayout(0, 2));
        partsGrid.setAlignmentX(Component.LEFT_ALIGNMENT);
        for (SkinParts.PartId part : SkinParts.PartId.values()) {
            JCheckBox box = new JCheckBox(partName(part), true);
            box.addActionListener(e -> viewport.setPartVisible(part, box.isSelected()));
            partsGrid.add(box);
        }
        partsPanel.add(partsGrid);

        JPanel viewButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 4));
        viewButtons.setAlignmentX(Component.LEFT_ALIGNMENT);
        JButton turnAround = new JButton(GetText.tr("Turn Around"));
        turnAround.addActionListener(e -> viewport.turnAround());
        viewButtons.add(turnAround);
        viewButtons.add(Box.createHorizontalStrut(6));
        JButton resetView = new JButton(GetText.tr("Reset View"));
        resetView.addActionListener(e -> viewport.resetView());
        viewButtons.add(resetView);
        partsPanel.add(viewButtons);
        side.add(partsPanel);

        JPanel texture = section(GetText.tr("Texture"));
        texturePanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        texture.add(texturePanel);
        side.add(texture);

        JScrollPane scroll = new JScrollPane(side);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        return scroll;
    }

    private JPanel section(String title) {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createTitledBorder(title),
                BorderFactory.createEmptyBorder(2, 4, 4, 4)));
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        return panel;
    }

    private JComponent buildBottomPanel() {
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setBorder(BorderFactory.createEmptyBorder(6, 10, 8, 10));

        status = new JLabel(helpText());
        bottom.add(status, BorderLayout.WEST);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));

        JButton newButton = new JButton(GetText.tr("New"));
        JPopupMenu newMenu = new JPopupMenu();
        JMenuItem steve = new JMenuItem(GetText.tr("Default (Classic)"));
        steve.addActionListener(e -> {
            if (confirmDiscard()) {
                loadDefault(false);
            }
        });
        newMenu.add(steve);
        JMenuItem alex = new JMenuItem(GetText.tr("Default (Slim)"));
        alex.addActionListener(e -> {
            if (confirmDiscard()) {
                loadDefault(true);
            }
        });
        newMenu.add(alex);
        JMenuItem blank = new JMenuItem(GetText.tr("Blank"));
        blank.addActionListener(e -> {
            if (confirmDiscard()) {
                model.loadBlank(model.isSlim());
            }
        });
        newMenu.add(blank);
        newButton.addActionListener(e -> newMenu.show(newButton, 0, newButton.getHeight()));
        buttons.add(newButton);

        JButton openButton = new JButton(GetText.tr("Open..."));
        openButton.addActionListener(e -> open());
        buttons.add(openButton);

        JButton saveButton = new JButton(GetText.tr("Save As..."));
        saveButton.addActionListener(e -> saveAs());
        buttons.add(saveButton);

        if (account != null) {
            JButton uploadButton = new JButton(GetText.tr("Use This Skin"));
            uploadButton.setToolTipText(account.offline
                    ? GetText.tr("Use this skin for {0} (only you will see it in game)", account.minecraftUsername)
                    : GetText.tr("Upload this skin to {0}", account.minecraftUsername));
            uploadButton.addActionListener(e -> upload());
            buttons.add(uploadButton);
        }

        JButton closeButton = new JButton(GetText.tr("Close"));
        closeButton.addActionListener(e -> close());
        buttons.add(closeButton);

        bottom.add(buttons, BorderLayout.EAST);
        return bottom;
    }

    private void setupKeys() {
        JComponent root = getRootPane();
        int menuKey = Toolkit.getDefaultToolkit().getMenuShortcutKeyMask();

        bind(root, KeyStroke.getKeyStroke(KeyEvent.VK_Z, menuKey), "undo", model::undo);
        bind(root, KeyStroke.getKeyStroke(KeyEvent.VK_Y, menuKey), "redo", model::redo);
        bind(root, KeyStroke.getKeyStroke(KeyEvent.VK_Z, menuKey | InputEvent.SHIFT_DOWN_MASK), "redo2",
                model::redo);
        bind(root, KeyStroke.getKeyStroke(KeyEvent.VK_S, menuKey), "save", this::saveAs);
        bind(root, KeyStroke.getKeyStroke(KeyEvent.VK_B, 0), "pencil", () -> selectTool(Tool.PENCIL));
        bind(root, KeyStroke.getKeyStroke(KeyEvent.VK_E, 0), "eraser", () -> selectTool(Tool.ERASER));
        bind(root, KeyStroke.getKeyStroke(KeyEvent.VK_G, 0), "fill", () -> selectTool(Tool.FILL));
        bind(root, KeyStroke.getKeyStroke(KeyEvent.VK_I, 0), "picker", () -> selectTool(Tool.PICKER));
    }

    private void bind(JComponent component, KeyStroke key, String name, Runnable action) {
        component.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(key, name);
        component.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    private void apply(int x, int y, SkinParts.Face face) {
        switch (tool) {
            case PENCIL:
                // the base layer can't be see through
                model.setPixel(x, y, face.overlay ? colour.getRGB() : colour.getRGB() | 0xFF000000);
                break;
            case ERASER:
                if (face.overlay) {
                    model.setPixel(x, y, 0);
                } else {
                    status.setText(GetText.tr("The base layer can't be erased, switch to the 2nd layer"));
                }
                break;
            case FILL:
                model.fill(x, y, face.overlay ? colour.getRGB() : colour.getRGB() | 0xFF000000, face.texX,
                        face.texY, face.cols, face.rows);
                break;
            default:
                break;
        }
    }

    private void selectTool(Tool value) {
        tool = value;
        toolButtons.get(value).setSelected(true);
    }

    private void setColour(Color value) {
        colour = value;
        colourButton.repaint();
    }

    private void addRecentColour(Color value) {
        recentColours.remove(value);
        recentColours.add(0, value);
        while (recentColours.size() > MAX_RECENT_COLOURS) {
            recentColours.remove(recentColours.size() - 1);
        }
        rebuildRecentColours();
    }

    private void rebuildRecentColours() {
        recentPanel.removeAll();
        for (Color recent : recentColours) {
            JButton swatch = new JButton(new SwatchIcon(() -> recent, 16));
            swatch.setMargin(new java.awt.Insets(1, 1, 1, 1));
            swatch.setFocusable(false);
            swatch.setToolTipText(String.format("#%06X", recent.getRGB() & 0xFFFFFF));
            swatch.addActionListener(e -> {
                setColour(recent);
                if (tool == Tool.ERASER || tool == Tool.PICKER) {
                    selectTool(Tool.PENCIL);
                }
            });
            recentPanel.add(swatch);
        }
        recentPanel.revalidate();
        recentPanel.repaint();
    }

    private void modelChanged() {
        viewport.repaint();
        texturePanel.repaint();
        undoButton.setEnabled(model.canUndo());
        redoButton.setEnabled(model.canRedo());
        if (modelType.getSelectedIndex() != (model.isSlim() ? 1 : 0)) {
            modelType.setSelectedIndex(model.isSlim() ? 1 : 0);
        }
        setTitle(GetText.tr("Skin Editor") + (account == null ? "" : " - " + account.minecraftUsername)
                + (model.isDirty() ? " *" : ""));
    }

    private void open() {
        JFileChooser chooser = new JFileChooser(FileSystem.SKINS.toFile());
        chooser.setDialogTitle(GetText.tr("Open Skin"));
        chooser.setFileFilter(new FileNameExtensionFilter(GetText.tr("Skin File (.png)"), "png"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION || !confirmDiscard()) {
            return;
        }

        try {
            java.awt.image.BufferedImage image = ImageIO.read(chooser.getSelectedFile());
            if (image == null || image.getWidth() % 64 != 0
                    || (image.getHeight() != image.getWidth() && image.getHeight() * 2 != image.getWidth())) {
                DialogManager.okDialog().setParent(this).setTitle(GetText.tr("Invalid Skin"))
                        .setContent(new HTMLBuilder().center().text(GetText.tr(
                                "The file you chose isn't a Minecraft skin.<br/><br/>Skins are 64x64 or 64x32 pixels."))
                                .build())
                        .setType(DialogManager.ERROR).show();
                return;
            }
            model.load(chooser.getSelectedFile());
        } catch (IOException e) {
            LogManager.logStackTrace("Failed to open skin in the skin editor", e);
        }
    }

    private boolean saveAs() {
        JFileChooser chooser = new JFileChooser(FileSystem.SKINS.toFile());
        chooser.setDialogTitle(GetText.tr("Save Skin"));
        chooser.setFileFilter(new FileNameExtensionFilter(GetText.tr("Skin File (.png)"), "png"));
        chooser.setSelectedFile(new File(account == null ? "skin.png" : account.minecraftUsername + ".png"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return false;
        }

        File file = chooser.getSelectedFile();
        if (!file.getName().toLowerCase(Locale.ENGLISH).endsWith(".png")) {
            file = new File(file.getParentFile(), file.getName() + ".png");
        }

        if (file.exists() && DialogManager.yesNoDialog().setParent(this).setTitle(GetText.tr("Replace File?"))
                .setContent(GetText.tr("{0} already exists. Do you want to replace it?", file.getName()))
                .setType(DialogManager.WARNING).show() != DialogManager.YES_OPTION) {
            return false;
        }

        try {
            model.save(file);
            model.setDirty(false);
            modelChanged();
            return true;
        } catch (IOException e) {
            LogManager.logStackTrace("Failed to save skin from the skin editor", e);
            DialogManager.okDialog().setParent(this).setTitle(GetText.tr("Error"))
                    .setContent(GetText.tr("The skin couldn't be saved. Please check the logs and try again."))
                    .setType(DialogManager.ERROR).show();
            return false;
        }
    }

    private void upload() {
        if (account.offline) {
            useForOfflineAccount();
            return;
        }

        File file = FileSystem.TEMP.resolve("skin-editor-upload.png").toFile();
        try {
            FileUtils.createDirectory(FileSystem.TEMP);
            model.save(file);
        } catch (IOException e) {
            LogManager.logStackTrace("Failed to write skin for upload", e);
            return;
        }

        String variant = model.isSlim() ? "slim" : "classic";
        ProgressDialog<Boolean> progressDialog = new ProgressDialog<>(GetText.tr("Updating Skin"), 0,
                GetText.tr("Updating Skin"), this);
        progressDialog.addThread(new Thread(() -> {
            account.changeSkinPreCheck();
            progressDialog.setReturnValue(MojangAPIUtils.uploadSkin(account, file, variant));
            progressDialog.close();
        }));
        progressDialog.start();

        if (!Boolean.TRUE.equals(progressDialog.getReturnValue())) {
            DialogManager.okDialog().setParent(this).setTitle(GetText.tr("Error Updating Skin"))
                    .setContent(new HTMLBuilder().center().text(GetText.tr(
                            "There was an error updating your skin.<br/><br/>Please check the logs and try again."))
                            .build())
                    .setType(DialogManager.ERROR).show();
            return;
        }

        account.updateSkin();
        model.setDirty(false);
        modelChanged();

        DialogManager.okDialog().setParent(this).setTitle(GetText.tr("Skin Updated"))
                .setContent(GetText.tr("Your skin has been updated. It can take a minute to show up in game."))
                .setType(DialogManager.INFO).show();
    }

    private void useForOfflineAccount() {
        File file = FileSystem.TEMP.resolve("skin-editor-offline.png").toFile();
        try {
            FileUtils.createDirectory(FileSystem.TEMP);
            model.save(file);
            account.setOfflineSkin(file, model.isSlim());
        } catch (IOException e) {
            LogManager.logStackTrace("Failed to set offline account skin", e);
            DialogManager.okDialog().setParent(this).setTitle(GetText.tr("Error"))
                    .setContent(GetText.tr("The skin couldn't be saved. Please check the logs and try again."))
                    .setType(DialogManager.ERROR).show();
            return;
        }

        model.setDirty(false);
        modelChanged();

        DialogManager.okDialog().setParent(this).setTitle(GetText.tr("Skin Updated"))
                .setContent(GetText.tr("Your skin has been updated. You'll see it the next time you start the game."))
                .setType(DialogManager.INFO).show();
    }

    private boolean confirmDiscard() {
        return !model.isDirty() || DialogManager.yesNoDialog().setParent(this)
                .setTitle(GetText.tr("Discard Changes?"))
                .setContent(GetText.tr("You have changes that haven't been saved or uploaded. Discard them?"))
                .setType(DialogManager.WARNING).show() == DialogManager.YES_OPTION;
    }

    private void close() {
        if (confirmDiscard()) {
            setVisible(false);
            dispose();
        }
    }

    private static String helpText() {
        return GetText.tr(
                "Left drag on the model to paint. Drag the background or right drag to turn it. Scroll to zoom.");
    }

    private static String partName(SkinParts.Face face) {
        return partName(face.part) + (face.overlay ? " (" + GetText.tr("2nd layer") + ")" : "");
    }

    private static String partName(SkinParts.PartId part) {
        switch (part) {
            case HEAD:
                return GetText.tr("Head");
            case BODY:
                return GetText.tr("Body");
            case RIGHT_ARM:
                return GetText.tr("Right Arm");
            case LEFT_ARM:
                return GetText.tr("Left Arm");
            case RIGHT_LEG:
                return GetText.tr("Right Leg");
            default:
                return GetText.tr("Left Leg");
        }
    }

    private static final class SwatchIcon implements Icon {
        private final java.util.function.Supplier<Color> colour;
        private final int size;

        SwatchIcon(java.util.function.Supplier<Color> colour, int size) {
            this.colour = colour;
            this.size = size;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            g.setColor(Color.LIGHT_GRAY);
            g.fillRect(x, y, size, size);
            g.setColor(Color.GRAY);
            g.fillRect(x, y, size / 2, size / 2);
            g.fillRect(x + size / 2, y + size / 2, size - size / 2, size - size / 2);
            g.setColor(colour.get());
            g.fillRect(x, y, size, size);
            g.setColor(Color.DARK_GRAY);
            g.drawRect(x, y, size - 1, size - 1);
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }
    }
}
