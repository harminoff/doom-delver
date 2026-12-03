package doomdelver.wad2delver;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.TransferHandler;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Image;
import java.awt.datatransfer.DataFlavor;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.prefs.Preferences;

/**
 * The Doom Delver importer: a small window for players to add maps to their My Maps mod ({@link MyMaps}).
 * It runs on Delver's own Java with delver.jar on the class path (see the importer's "Import Maps.bat"),
 * so nothing else needs installing.
 *
 * usage: Importer [DELVER_FOLDER [FILE...]]   (files: WADs, or .zip / .pk3 archives holding one; they are
 * what the player dropped on the launcher)
 */
public final class Importer {
    private final File gameDir;
    private final MyMaps myMaps;
    private final Preferences prefs = Preferences.userRoot().node("doomdelver/importer");

    private final JFrame frame = new JFrame("Doom Delver - Import Maps");
    private final JTextField wadField = new JTextField();
    private final DefaultListModel<String> mapModel = new DefaultListModel<>();
    private final JList<String> mapList = new JList<>(mapModel);
    private final JTextArea aboutText = new JTextArea();
    private final JLabel picture = new JLabel("", SwingConstants.CENTER);
    private final JButton importButton = new Flat("Import maps", true);
    /** How maps are lit, as the player reads it and as {@link Converter.Options#lighting} names it. */
    private static final String[][] LIGHTING = {
            {"Moody: pools of light and shadow", "pools"},
            {"Doom: each room as bright as in Doom", "sectors"},
            {"Bright: everything fully lit", "even"}};
    private final javax.swing.JComboBox<String> lighting = new javax.swing.JComboBox<>();
    private final JCheckBox sounds = new JCheckBox("Doom sounds");
    private final JCheckBox music = new JCheckBox("Doom music");
    private final JCheckBox textures = new JCheckBox("Doom textures");
    private final JCheckBox names = new JCheckBox("Doom map names");
    private final JCheckBox sprites = new JCheckBox("Doom item sprites");
    private final JCheckBox monsters = new JCheckBox("Doom monster sprites");
    private final JCheckBox thinWalls = new JCheckBox("Thin walls (experimental)");
    private final JCheckBox statusBar = new JCheckBox("Doom status bar");
    private final JLabel soundsNote = new JLabel(" ");
    private final DefaultListModel<MyMaps.Slot> slotModel = new DefaultListModel<>();
    private final JList<MyMaps.Slot> slotList = new JList<>(slotModel);
    private final JLabel slotLabel = new JLabel();
    private final JLabel status = new JLabel(" ");
    private final JLabel running = new JLabel(" ");
    /** Mods switched in "Mods..." (key -> on), made in Delver's list when Play is pressed. */
    private final java.util.Map<String, Boolean> wantedMods = new java.util.LinkedHashMap<>();
    private ModSetup modSetup;
    private final JProgressBar progress = new JProgressBar();
    private final JTextArea logText = new JTextArea(3, 60);
    private final List<JButton> busyButtons = new ArrayList<>();
    private Path wad;
    private SwingWorker<?, ?> picturing;

    Importer(File gameDir) {
        this.gameDir = gameDir;
        this.myMaps = new MyMaps(MyMaps.inGame(gameDir));
        build();
        refreshSlots();
        writeLauncher();
        checkRunning();
    }

    public static void main(String[] args) {
        // Plain drawing, set before Java starts its own: with Direct3D the window can come up blank white
        // (seen over a remote desktop session), and a window this simple gains nothing from it.
        System.setProperty("sun.java2d.d3d", "false");
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // the default look is fine
        }
        File game = args.length > 0 ? new File(args[0]) : findGameDir();
        if (game == null || !new File(game, "delver.jar").exists()) {
            JOptionPane.showMessageDialog(null, "Couldn't find Delver. Run \"Import Maps.bat\" from the Doom Delver mod's importer folder.",
                    "Doom Delver importer", JOptionPane.ERROR_MESSAGE);
            return;
        }
        List<File> files = new ArrayList<>();
        for (int i = 1; i < args.length; i++) if (new File(args[i]).isFile()) files.add(new File(args[i]));
        SwingUtilities.invokeLater(() -> {
            Importer app = new Importer(game);
            app.frame.setVisible(true);
            app.offerShortcut();
            app.offerStatusBar();
            if (!files.isEmpty()) app.dropped(files);
        });
    }

    /** The folder holding the delver.jar we were started with. */
    private static File findGameDir() {
        try {
            return new File(com.interrupt.dungeoneer.game.Game.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParentFile();
        } catch (Exception ex) {
            return null;
        }
    }

    /** The folder this importer runs from (where its jar and launchers are), or null if that can't be told. */
    private static File home() {
        try {
            File jar = new File(Importer.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return jar.isFile() ? jar.getParentFile() : null;
        } catch (Exception ex) {
            return null;
        }
    }

    JFrame frame() {
        return frame;
    }

    // ---------------------------------------------------------------- how it looks

    /**
     * The window's own look: dark, flat and roomy, drawn here so it needs no library and looks the same on
     * every system. Dialogs and the file chooser keep the system's look.
     */
    private static final Color BACK = new Color(0x1b1d22), CARD = new Color(0x25282f), FIELD = new Color(0x1f2228),
            LINE = new Color(0x363a44), TEXT = new Color(0xe8e9ec), DIM = new Color(0x9aa0ab),
            ACCENT = new Color(0xe07a2f), ACCENT_HOT = new Color(0xf08f45), BUTTON = new Color(0x333842), BUTTON_HOT = new Color(0x414753);

    private static Font font(int style, float size) {
        for (String name : new String[] {"Segoe UI", "SF Pro Text", "Helvetica Neue", "Noto Sans", Font.SANS_SERIF}) {
            Font f = new Font(name, style, Math.round(size));
            if (f.getFamily().equalsIgnoreCase(name) || name.equals(Font.SANS_SERIF)) return f.deriveFont(size);
        }
        return new Font(Font.SANS_SERIF, style, Math.round(size));
    }

    /** A flat button with rounded corners: the accent colour for the main action, grey for the rest. */
    private static final class Flat extends JButton {
        private final boolean primary;
        private boolean hot;

        Flat(String text, boolean primary) {
            super(text);
            this.primary = primary;
            setContentAreaFilled(false);
            setFocusPainted(false);
            setBorderPainted(false);
            setOpaque(false);
            setForeground(primary ? Color.WHITE : TEXT);
            setFont(font(primary ? Font.BOLD : Font.PLAIN, primary ? 14f : 12.5f));
            setBorder(BorderFactory.createEmptyBorder(primary ? 9 : 6, primary ? 22 : 13, primary ? 9 : 6, primary ? 22 : 13));
            setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseEntered(java.awt.event.MouseEvent e) {
                    hot = true;
                    repaint();
                }

                @Override
                public void mouseExited(java.awt.event.MouseEvent e) {
                    hot = false;
                    repaint();
                }
            });
        }

        @Override
        protected void paintComponent(java.awt.Graphics g0) {
            java.awt.Graphics2D g = (java.awt.Graphics2D) g0.create();
            g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            Color fill = primary ? (hot ? ACCENT_HOT : ACCENT) : (hot ? BUTTON_HOT : BUTTON);
            if (!isEnabled()) fill = new Color(0x2c3038);
            else if (getModel().isPressed()) fill = fill.darker();
            g.setColor(fill);
            g.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
            g.dispose();
            setForeground(!isEnabled() ? new Color(0x6c727d) : primary ? Color.WHITE : TEXT);
            super.paintComponent(g0);
        }
    }

    private JButton button(String text, Runnable action) {
        JButton b = new Flat(text, false);
        b.addActionListener(e -> action.run());
        busyButtons.add(b);
        return b;
    }

    /** A scroll pane with no border and a thin flat scroll bar. */
    private static JScrollPane scroll(java.awt.Component c) {
        JScrollPane sp = new JScrollPane(c);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.getViewport().setBackground(FIELD);
        sp.setBackground(FIELD);
        for (javax.swing.JScrollBar bar : new javax.swing.JScrollBar[] {sp.getVerticalScrollBar(), sp.getHorizontalScrollBar()}) {
            bar.setPreferredSize(new Dimension(10, 10));
            bar.setBackground(FIELD);
            bar.setUnitIncrement(16);
            bar.setUI(new javax.swing.plaf.basic.BasicScrollBarUI() {
                @Override
                protected void configureScrollBarColors() {
                    thumbColor = new Color(0x4a505c);
                    trackColor = FIELD;
                }

                @Override
                protected JButton createDecreaseButton(int o) {
                    return none();
                }

                @Override
                protected JButton createIncreaseButton(int o) {
                    return none();
                }

                private JButton none() {
                    JButton b = new JButton();
                    b.setPreferredSize(new Dimension(0, 0));
                    return b;
                }

                @Override
                protected void paintThumb(java.awt.Graphics g0, javax.swing.JComponent c2, java.awt.Rectangle r) {
                    java.awt.Graphics2D g = (java.awt.Graphics2D) g0.create();
                    g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setColor(thumbColor);
                    g.fillRoundRect(r.x + 2, r.y + 2, r.width - 4, r.height - 4, 6, 6);
                    g.dispose();
                }
            });
        }
        return sp;
    }

    /** A card: a small heading over its content, on a rounded panel. */
    private static JPanel titled(String title, java.awt.Component c) {
        JPanel card = new JPanel(new BorderLayout(0, 8)) {
            @Override
            protected void paintComponent(java.awt.Graphics g0) {
                java.awt.Graphics2D g = (java.awt.Graphics2D) g0.create();
                g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(CARD);
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                g.dispose();
            }
        };
        card.setOpaque(false);
        card.setBorder(BorderFactory.createEmptyBorder(12, 14, 14, 14));
        JLabel head = new JLabel(title.toUpperCase(Locale.ROOT));
        head.setFont(font(Font.BOLD, 11f));
        head.setForeground(DIM);
        card.add(head, BorderLayout.NORTH);
        card.add(c, BorderLayout.CENTER);
        return card;
    }

    private static JPanel clear(java.awt.LayoutManager layout) {
        JPanel p = new JPanel(layout);
        p.setOpaque(false);
        return p;
    }

    private static void dark(JTextArea t) {
        t.setBackground(FIELD);
        t.setForeground(TEXT);
        t.setCaretColor(TEXT);
        t.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        t.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
    }

    /** A list on the dark field, with roomy rows; the selection is the accent colour. */
    private static <T> void dark(JList<T> list, java.util.function.Function<T, String> html) {
        list.setBackground(FIELD);
        list.setForeground(TEXT);
        list.setFixedCellHeight(28);
        list.setCellRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            @SuppressWarnings("unchecked")
            public java.awt.Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean selected, boolean focus) {
                JLabel cell = (JLabel) super.getListCellRendererComponent(l, value, index, selected, false);
                cell.setText("<html>" + html.apply((T) value) + "</html>");
                cell.setFont(font(Font.PLAIN, 13f));
                cell.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
                cell.setBackground(selected ? new Color(0x4a3524) : FIELD);
                cell.setForeground(TEXT);
                return cell;
            }
        });
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void build() {
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBackground(BACK);
        root.setBorder(BorderFactory.createEmptyBorder(16, 16, 14, 16));

        // 1. Title, and picking a WAD.
        JLabel title = new JLabel("Import Doom maps");
        title.setFont(font(Font.BOLD, 22f));
        title.setForeground(TEXT);
        JLabel note = new JLabel("<html><body style='width: 700px'>Drop a WAD, or a .zip or .pk3 holding one, anywhere on this window. "
                + "Any Doom WAD you own works: a game's own, community-made maps, or yours. Imported maps stay on this computer; "
                + "before sharing maps converted from someone else's WAD, check the author's terms in its text file.</html>");
        note.setFont(font(Font.PLAIN, 12.5f));
        note.setForeground(DIM);
        wadField.setEditable(false);
        wadField.setBackground(FIELD);
        wadField.setForeground(TEXT);
        wadField.setCaretColor(TEXT);
        wadField.setFont(font(Font.PLAIN, 13f));
        wadField.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LINE), BorderFactory.createEmptyBorder(6, 9, 6, 9)));
        wadField.setText("No file chosen yet");
        JPanel pick = clear(new BorderLayout(8, 0));
        pick.add(wadField, BorderLayout.CENTER);
        pick.add(button("Choose a file...", this::chooseWad), BorderLayout.EAST);
        JPanel head = clear(new BorderLayout(0, 6));
        head.add(title, BorderLayout.NORTH);
        head.add(note, BorderLayout.CENTER);
        JPanel top = clear(new BorderLayout(0, 12));
        top.add(head, BorderLayout.NORTH);
        top.add(pick, BorderLayout.SOUTH);

        // 2. Its maps, a picture of the one selected, and its text file.
        mapList.setVisibleRowCount(8);
        mapList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) showPicture();
        });
        dark(mapList, name -> esc(name));
        JPanel maps = titled("Maps", scroll(mapList));
        maps.setPreferredSize(new Dimension(170, 280));
        picture.setPreferredSize(new Dimension(196, 240));
        picture.setOpaque(true);
        picture.setBackground(new Color(0x14141a));
        picture.setForeground(DIM);
        picture.setFont(font(Font.PLAIN, 12f));
        JPanel shown = titled("From above", picture);
        shown.setPreferredSize(new Dimension(226, 280));
        aboutText.setEditable(false);
        aboutText.setLineWrap(false);
        dark(aboutText);
        JPanel about = titled("About this WAD", scroll(aboutText));
        JPanel left = clear(new BorderLayout(12, 0));
        left.add(maps, BorderLayout.WEST);
        left.add(shown, BorderLayout.CENTER);
        JPanel wadSplit = clear(new BorderLayout(12, 0));
        wadSplit.add(left, BorderLayout.WEST);
        wadSplit.add(about, BorderLayout.CENTER);
        wadSplit.setPreferredSize(new Dimension(920, 280));
        wadSplit.setMinimumSize(new Dimension(600, 240));

        // 3. Options and import.
        JPanel options = clear(new FlowLayout(FlowLayout.LEFT, 12, 0));
        importButton.setEnabled(false);
        importButton.addActionListener(e -> importSelected());
        options.add(importButton);
        JLabel skills = new JLabel("Each map comes at three difficulties and as a roguelike; you pick in game.");
        skills.setFont(font(Font.PLAIN, 12.5f));
        skills.setForeground(DIM);
        options.add(skills);

        // Settings that shape how a map is converted. They are remembered, and apply to maps imported from now on.
        JPanel settings = clear(new FlowLayout(FlowLayout.LEFT, 12, 0));
        JLabel lightLabel = new JLabel("Lighting");
        lightLabel.setFont(font(Font.PLAIN, 12.5f));
        lightLabel.setForeground(TEXT);
        settings.add(lightLabel);
        for (String[] l : LIGHTING) lighting.addItem(l[0]);
        String savedLight = prefs.get("lighting", "pools");
        for (int i = 0; i < LIGHTING.length; i++) if (LIGHTING[i][1].equals(savedLight)) lighting.setSelectedIndex(i);
        lighting.setFont(font(Font.PLAIN, 12.5f));
        lighting.setFocusable(false);
        // A plain look that takes the window's colours; the system's own stays white.
        lighting.setUI(new javax.swing.plaf.basic.BasicComboBoxUI() {
            @Override
            protected JButton createArrowButton() {
                JButton b = new javax.swing.plaf.basic.BasicArrowButton(SwingConstants.SOUTH, FIELD, FIELD, TEXT, FIELD);
                b.setBorder(BorderFactory.createEmptyBorder());
                return b;
            }

            @Override
            public void paintCurrentValueBackground(java.awt.Graphics g, java.awt.Rectangle bounds, boolean hasFocus) {
                g.setColor(FIELD);
                g.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
            }
        });
        lighting.setBackground(FIELD);
        lighting.setForeground(TEXT);
        lighting.setBorder(BorderFactory.createLineBorder(new Color(0x3a3f4a)));
        lighting.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, selected, focus);
                l.setBackground(selected && index >= 0 ? new Color(0x3a3f4a) : FIELD);
                l.setForeground(TEXT);
                l.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
                return l;
            }
        });
        lighting.addActionListener(e -> {
            prefs.put("lighting", LIGHTING[Math.max(0, lighting.getSelectedIndex())][1]);
            settingChanged();
        });
        settings.add(lighting);
        sounds.setOpaque(false);
        sounds.setForeground(TEXT);
        sounds.setFont(font(Font.PLAIN, 12.5f));
        sounds.setFocusPainted(false);
        sounds.setSelected(prefs.getBoolean("sounds", false) && myMaps.soundCount() > 0);
        sounds.addActionListener(e -> soundsToggled());
        sounds.setToolTipText("Monsters, guns, doors and lifts use Doom's sound effects, copied from a WAD you own. Off, they use Delver's.");
        settings.add(sounds);
        music.setOpaque(false);
        music.setForeground(TEXT);
        music.setFont(font(Font.PLAIN, 12.5f));
        music.setFocusPainted(false);
        music.setSelected(prefs.getBoolean("music", false));
        music.setToolTipText("Each map plays its Doom music, converted from a WAD you own. Off, it plays Delver's own dungeon music.");
        music.addActionListener(e -> musicToggled());
        soundsNote.setFont(font(Font.PLAIN, 12.5f));
        soundsNote.setForeground(DIM);
        settings.add(soundsNote);
        settings.add(music);

        // A second row: how maps look and what they are called.
        JPanel looks = clear(new FlowLayout(FlowLayout.LEFT, 12, 0));
        JLabel looksLabel = new JLabel("Looks    ");
        looksLabel.setFont(font(Font.PLAIN, 12.5f));
        looksLabel.setForeground(TEXT);
        looks.add(looksLabel);
        for (JCheckBox box : new JCheckBox[] {textures, thinWalls, sprites, monsters, statusBar, names}) {
            box.setOpaque(false);
            box.setForeground(TEXT);
            box.setFont(font(Font.PLAIN, 12.5f));
            box.setFocusPainted(false);
            looks.add(box);
        }
        textures.setSelected(prefs.getBoolean("textures", false));
        textures.setToolTipText("Floors, ceilings, walls and liquids use Doom's own textures, copied from a WAD you own. Off, they use Delver's.");
        textures.addActionListener(e -> texturesToggled());
        sprites.setSelected(prefs.getBoolean("sprites", false));
        sprites.setToolTipText("Ammo, the small bonuses, keys, barrels and decorations are drawn with Doom's own sprites, copied from a WAD you own.");
        sprites.addActionListener(e -> spritesToggled());
        myMaps.useSprites = sprites.isSelected();
        monsters.setSelected(prefs.getBoolean("monsters", false));
        monsters.setToolTipText("Doom's monsters are drawn with Doom's own sprites, copied from a WAD you own. They behave as before.");
        monsters.addActionListener(e -> spritesToggled());
        myMaps.useMonsterSprites = monsters.isSelected();
        thinWalls.setSelected(prefs.getBoolean("thinWalls", false));
        thinWalls.setToolTipText("With Doom textures: walls and window frames thinner than a tile are drawn at their own thickness. New, and may look odd in places.");
        thinWalls.addActionListener(e -> {
            prefs.putBoolean("thinWalls", thinWalls.isSelected());
            settingChanged();
        });
        statusBar.setSelected(prefs.getBoolean("statusBar", false));
        statusBar.setToolTipText("A status bar laid out as Doom's, in Delver's own style (ammo, health, level, Doom's face, armour, keys, "
                + "gold), in place of Delver's health bar. The face is copied from a WAD you own. Needs code mods switched on in Delver.");
        statusBar.addActionListener(e -> statusBarToggled(true));
        myMaps.useStatusBar = statusBar.isSelected();
        names.setSelected(prefs.getBoolean("names", true));
        names.setToolTipText("A map is called by its own name where that is known (\"Hangar\"), not by its number (\"E1M1\").");
        names.addActionListener(e -> {
            prefs.putBoolean("names", names.isSelected());
            settingChanged();
        });
        showSoundCount();

        // 4. What's in My Maps.
        slotList.setVisibleRowCount(5);
        dark(slotList, s -> "<b style='color:#e07a2f'>" + String.format("%02d", s.number) + "</b>&nbsp;&nbsp;&nbsp;" + esc(s.name)
                + "&nbsp;&nbsp;<span style='color:#8b919c'>" + esc(s.source) + (s.skills ? "" : " &middot; one difficulty") + "</span>");
        JScrollPane slotScroll = scroll(slotList);
        slotScroll.setPreferredSize(new Dimension(900, 146));
        JPanel slotButtons = clear(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        slotButtons.add(button("Move up", () -> moveSelected(true)));
        slotButtons.add(button("Move down", () -> moveSelected(false)));
        slotButtons.add(button("Rename", this::renameSelected));
        slotButtons.add(button("Remove", this::removeSelected));
        slotButtons.add(button("Update all", this::updateAll));
        slotButtons.add(button("Add a DelvEdit level", this::addDelverLevel));
        slotLabel.setFont(font(Font.PLAIN, 12.5f));
        slotLabel.setForeground(DIM);
        JPanel slotBar = clear(new BorderLayout(6, 0));
        slotBar.add(slotLabel, BorderLayout.WEST);
        slotBar.add(slotButtons, BorderLayout.EAST);
        JPanel slots = clear(new BorderLayout(0, 10));
        slots.add(slotScroll, BorderLayout.CENTER);
        slots.add(slotBar, BorderLayout.SOUTH);
        JPanel mine = titled("My Maps, in the order they hang in the game", slots);
        mine.setToolTipText(myMaps.dir.toString());
        mine.setPreferredSize(new Dimension(920, 250));
        mine.setMinimumSize(new Dimension(600, 220));

        // 5. What happened, and what next.
        status.setFont(font(Font.BOLD, 13.5f));
        status.setForeground(TEXT);
        progress.setVisible(false);
        progress.setBorderPainted(false);
        progress.setPreferredSize(new Dimension(180, 6));
        progress.setBackground(LINE);
        progress.setForeground(ACCENT);
        progress.setUI(new javax.swing.plaf.basic.BasicProgressBarUI());
        JPanel statusBar = clear(new BorderLayout(12, 0));
        statusBar.add(status, BorderLayout.CENTER);
        JPanel bar = clear(new java.awt.GridBagLayout());
        bar.add(progress);
        statusBar.add(bar, BorderLayout.EAST);
        running.setFont(font(Font.PLAIN, 12.5f));
        running.setForeground(ACCENT_HOT);
        JPanel next = clear(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        next.add(running);
        next.add(button("Add a shortcut", () -> makeShortcuts(true)));
        JButton modsButton = button("Mods...", this::showMods);
        modsButton.setToolTipText("Delver's mods: switch the others on or off for Doom Delver. The ones it needs stay on.");
        next.add(modsButton);
        JButton playButton = button("Play Doom Delver", this::play);
        playButton.setToolTipText("Sets Delver's mods as in Mods... (closing Delver first if it is running), then starts it.");
        next.add(playButton);
        JPanel bottomBar = clear(new BorderLayout(8, 0));
        bottomBar.add(statusBar, BorderLayout.CENTER);
        bottomBar.add(next, BorderLayout.EAST);

        logText.setEditable(false);
        dark(logText);
        logText.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        logText.setForeground(DIM);
        JPanel log = titled("Details", scroll(logText));
        JPanel south = clear(new BorderLayout(0, 10));
        south.add(bottomBar, BorderLayout.NORTH);
        south.add(log, BorderLayout.CENTER);

        JPanel middle = clear(null);
        middle.setLayout(new BoxLayout(middle, BoxLayout.Y_AXIS));
        wadSplit.setAlignmentX(0f);
        options.setAlignmentX(0f);
        settings.setAlignmentX(0f);
        looks.setAlignmentX(0f);
        mine.setAlignmentX(0f);
        middle.add(wadSplit);
        middle.add(Box.createVerticalStrut(12));
        middle.add(options);
        middle.add(Box.createVerticalStrut(10));
        middle.add(settings);
        middle.add(Box.createVerticalStrut(8));
        middle.add(looks);
        middle.add(Box.createVerticalStrut(12));
        middle.add(mine);

        root.add(top, BorderLayout.NORTH);
        root.add(middle, BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);
        frame.setContentPane(root);
        frame.getContentPane().setBackground(BACK);
        frame.setSize(new Dimension(1000, 970));
        frame.setMinimumSize(new Dimension(900, 890));
        frame.setLocationRelativeTo(null);

        // Files dropped anywhere on the window.
        root.setTransferHandler(new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport support) {
                return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
            }

            @Override
            @SuppressWarnings("unchecked")
            public boolean importData(TransferSupport support) {
                try {
                    dropped((List<File>) support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor));
                    return true;
                } catch (Exception ex) {
                    return false;
                }
            }
        });
        log("Imported maps go into a separate mod, " + MyMaps.FOLDER + ", so updates to Doom Delver never touch them.");
        log("In the game they hang as pictures east of where you start: walk into one and pick a difficulty.");
        say("Choose a WAD, or drop one here.");
    }

    private void chooseWad() {
        JFileChooser chooser = new JFileChooser(prefs.get("lastFolder", null));
        chooser.setFileFilter(new FileNameExtensionFilter("Doom WADs, and .zip or .pk3 files holding one", "wad", "zip", "pk3"));
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        openFile(chooser.getSelectedFile().toPath());
    }

    /** One file opens for a look; several are imported whole, one after the other. */
    private void dropped(List<File> files) {
        List<Path> usable = new ArrayList<>();
        for (File f : files) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (f.isFile() && (n.endsWith(".wad") || n.endsWith(".zip") || n.endsWith(".pk3"))) usable.add(f.toPath());
        }
        if (usable.isEmpty()) {
            say("That isn't a WAD, or a .zip or .pk3 holding one.");
            return;
        }
        if (usable.size() == 1) {
            openFile(usable.get(0));
            return;
        }
        Converter.Options o = options();
        runInBackground("Importing every map of " + usable.size() + " files...", usable.size(), () -> {
            int done = 0;
            StringBuilder all = new StringBuilder();
            for (Path p : usable) {
                done += myMaps.importWad(myMaps.wadFrom(p), new ArrayList<>(), o, this::log);
                all.append(myMaps.lastSummary).append(' ');
                step();
            }
            myMaps.lastSummary = all.toString().trim();
            return done;
        });
    }

    /** Opens a WAD, or the WAD inside a .zip or .pk3, and lists its maps. */
    void openFile(Path chosen) {
        prefs.put("lastFolder", chosen.toAbsolutePath().getParent().toString());
        try {
            openWad(myMaps.wadFrom(chosen));
        } catch (IOException ex) {
            say("Couldn't open " + chosen.getFileName() + ": " + ex.getMessage());
        }
    }

    void openWad(Path p) {
        mapModel.clear();
        aboutText.setText("");
        importButton.setEnabled(false);
        wad = null;
        wadField.setText(p.toString());
        try {
            Wad w = Wad.read(p);
            List<String> names = w.mapNames();
            if (names.isEmpty()) {
                say(p.getFileName() + " has no maps.");
                return;
            }
            wad = p;
            for (String n : names) mapModel.addElement(n);
            mapList.setSelectionInterval(0, names.size() - 1);
            aboutText.setText(textFile(p));
            aboutText.setCaretPosition(0);
            importButton.setEnabled(true);
            String title = Main.titleFromTextFile(p);
            int here = 0;
            for (MyMaps.Slot s : myMaps.slots()) if (s.source.toLowerCase(Locale.ROOT).startsWith(p.getFileName().toString().toLowerCase(Locale.ROOT) + " ")) here++;
            say("Opened " + p.getFileName() + (title != null ? " (\"" + title + "\")" : "") + ": " + names.size() + " map(s)."
                    + (here > 0 ? " " + here + " are already in My Maps and will be replaced, not added twice." : "") + " Press Import maps.");
        } catch (IOException ex) {
            say("Couldn't read " + p.getFileName() + ": " + ex.getMessage());
        }
    }

    /** Draws the selected map from above, as its picture in the game will show it. Converted in the background. */
    private void showPicture() {
        if (picturing != null) picturing.cancel(true);
        String map = mapList.getSelectedValue();
        Path from = wad;
        picture.setIcon(null);
        if (map == null || from == null) {
            picture.setText("");
            return;
        }
        picture.setText(map + "...");
        picturing = new SwingWorker<BufferedImage, Void>() {
            @Override
            protected BufferedImage doInBackground() throws Exception {
                PrintStream old = System.out;
                System.setOut(new PrintStream(new OutputStream() {
                    @Override
                    public void write(int b) {
                        // a preview's messages aren't worth showing
                    }
                }));
                try {
                    Converter.Options o = new Converter.Options();
                    o.things = false;
                    File png = File.createTempFile("doomdelver-preview", ".png");
                    try {
                        Gallery.writePicture(Converter.convert(DoomMap.read(Wad.read(from), map), o).level, png);
                        BufferedImage all = javax.imageio.ImageIO.read(png);
                        return all.getSubimage(all.getWidth() / 4, 0, all.getWidth() * 3 / 4, all.getHeight());
                    } finally {
                        png.delete();
                    }
                } finally {
                    System.setOut(old);
                }
            }

            @Override
            protected void done() {
                if (isCancelled()) return;
                try {
                    BufferedImage img = get();
                    picture.setText("");
                    picture.setIcon(new ImageIcon(img.getScaledInstance(144, 192, Image.SCALE_REPLICATE)));
                } catch (Exception ex) {
                    picture.setText("(no picture: this map can't be converted)");
                }
            }
        };
        picturing.execute();
    }

    /** The idgames-style text file next to the WAD (same name, .txt), if there is one. */
    private static String textFile(Path wadPath) {
        String base = wadPath.getFileName().toString().replaceFirst("(?i)\\.wad$", "");
        Path dir = wadPath.toAbsolutePath().getParent();
        try (java.util.stream.Stream<Path> files = Files.list(dir)) {
            Path txt = files.filter(x -> x.getFileName().toString().equalsIgnoreCase(base + ".txt")).findFirst().orElse(null);
            if (txt != null) return new String(Files.readAllBytes(txt), StandardCharsets.ISO_8859_1);
        } catch (IOException ignored) {
            // fall through
        }
        return "(No text file found next to this WAD. Community WADs usually come with one, giving the author's terms.)";
    }

    private void importSelected() {
        if (wad == null) return;
        List<String> chosen = new ArrayList<>(mapList.getSelectedValuesList());
        if (chosen.isEmpty()) {
            say("Select at least one map.");
            return;
        }
        Converter.Options o = options();
        Path target = wad;
        runInBackground("Importing " + chosen.size() + " map(s) from " + target.getFileName() + "...", chosen.size(),
                () -> myMaps.importWad(target, chosen, o, line -> {
                    log(line);
                    step();
                }));
    }

    /**
     * The converter's options as the window has them now. Also tells My Maps whether to use Doom sounds.
     * A map always gets its monsters and items, in Doom's places: the boxes choose only whether they look and
     * sound like Doom's or Delver's. (The window once had a box that left them out, and a map imported with
     * it unticked was simply empty.)
     */
    private Converter.Options options() {
        Converter.Options o = new Converter.Options();
        o.lighting = LIGHTING[Math.max(0, lighting.getSelectedIndex())][1];
        myMaps.useSounds = sounds.isSelected();
        myMaps.useMusic = music.isSelected();
        myMaps.musicWad = gameWad();
        myMaps.useTextures = textures.isSelected();
        myMaps.useNames = names.isSelected();
        myMaps.useThinWalls = thinWalls.isSelected();
        myMaps.useSprites = sprites.isSelected();
        myMaps.useMonsterSprites = monsters.isSelected();
        myMaps.useStatusBar = statusBar.isSelected();
        return o;
    }

    private void showSoundCount() {
        int n = myMaps.soundCount();
        soundsNote.setText(n > 0 ? n + " sounds held" : " ");
    }

    /** A setting only shapes maps converted from now on: say how to bring the others along. */
    private void settingChanged() {
        if (!myMaps.slots().isEmpty()) say("Setting saved. It applies to maps imported from now on; press \"Update all\" to convert the ones you have again.");
    }

    /** The Doom game's WAD the player chose for music, or null if none is set or it has gone. */
    private Path gameWad() {
        String p = prefs.get("gameWad", "");
        return !p.isEmpty() && new java.io.File(p).isFile() ? java.nio.file.Paths.get(p) : null;
    }

    /**
     * A map's music comes from its own WAD when it has some; most community maps use the music of the game
     * they were made for. The first time the box is ticked, ask for that game's WAD and remember where it is.
     */
    private void spritesToggled() {
        boolean any = sprites.isSelected() || monsters.isSelected();
        if (any && gameWad() == null) {
            int ok = JOptionPane.showConfirmDialog(frame, "Doom's sprites are in a Doom game's own WAD (doom.wad, doom2.wad, or Freedoom's). Choose one you\n"
                    + "own and the sprites your maps use are copied into your My Maps folder.\n"
                    + "Nothing is uploaded or shared.", "Doom item sprites", JOptionPane.OK_CANCEL_OPTION);
            if (ok == JOptionPane.OK_OPTION) {
                JFileChooser chooser = new JFileChooser(prefs.get("lastFolder", null));
                chooser.setDialogTitle("Choose a Doom game's WAD to take sprites from");
                chooser.setFileFilter(new FileNameExtensionFilter("Doom WAD files", "wad"));
                if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
                    prefs.put("gameWad", chooser.getSelectedFile().getAbsolutePath());
                }
            }
        }
        myMaps.useSprites = sprites.isSelected();
        myMaps.useMonsterSprites = monsters.isSelected();
        try {
            if (any && gameWad() != null) {
                int held = myMaps.addSprites(gameWad());
                if (held == 0) say(gameWad().getFileName() + " has none of Doom's sprites in it. A Doom game's own WAD does.");
            } else if (any) {
                say("No Doom game's WAD chosen, so there are no sprites to use yet.");
            }
            myMaps.refresh(); // write the mod's things again, as the boxes now have them
        } catch (Exception ex) {
            say("Couldn't set up Doom's sprites: " + ex.getMessage());
        }
        prefs.putBoolean("sprites", sprites.isSelected());
        prefs.putBoolean("monsters", monsters.isSelected());
        settingChanged();
    }

    /**
     * Doom's status bar: its pictures are written into My Maps from the game's WAD at once (no "Update all"
     * needed), and the bar is drawn by Doom Delver's code, which needs the code mod loader in delver.jar.
     * {@code byHand} is false when it comes from the first-run question, which has already explained the loader.
     */
    private void statusBarToggled(boolean byHand) {
        boolean on = statusBar.isSelected();
        prefs.putBoolean("statusBar", on);
        prefs.putBoolean("askedStatusBar", true);
        if (on && gameWad() == null) {
            int ok = JOptionPane.showConfirmDialog(frame, "The status bar's face is Doom's, from a Doom game's own WAD (doom.wad, doom2.wad, or Freedoom's).\n"
                    + "Choose one you own and its pictures are copied into your My Maps folder.\n"
                    + "Nothing is uploaded or shared.", "Doom status bar", JOptionPane.OK_CANCEL_OPTION);
            if (ok == JOptionPane.OK_OPTION) {
                JFileChooser chooser = new JFileChooser(prefs.get("lastFolder", null));
                chooser.setDialogTitle("Choose a Doom game's WAD to take the status bar from");
                chooser.setFileFilter(new FileNameExtensionFilter("Doom WAD files", "wad"));
                if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
                    prefs.put("gameWad", chooser.getSelectedFile().getAbsolutePath());
                }
            }
        }
        myMaps.useStatusBar = on;
        try {
            myMaps.statusBar(gameWad() == null ? null : Wad.read(gameWad()), null, this::say);
        } catch (Exception ex) {
            say("Couldn't set up Doom's status bar: " + ex.getMessage());
            return;
        }
        if (!on) {
            say("Doom's status bar is off: Delver's own health bar is back. The code mod loader stays in delver.jar "
                    + "(other code mods, such as Delver HD, use it); Steam's \"verify integrity of game files\" takes it out.");
            return;
        }
        if (!StatusBarArt.present(myMaps.dir)) return; // said why already
        if (CodeMods.installed(gameDir)) {
            say("Doom's status bar is on. It shows from the next time you start Delver.");
            return;
        }
        if (byHand) {
            int ok = JOptionPane.showConfirmDialog(frame, LOADER_TEXT, "Doom status bar", JOptionPane.OK_CANCEL_OPTION);
            if (ok != JOptionPane.OK_OPTION) {
                say("Doom's status bar pictures are ready; it shows once code mods are switched on (tick the box again).");
                return;
            }
        }
        switchCodeModsOn();
    }

    private static final String LOADER_TEXT = "Delver only runs a mod's code with a code mod loader, and the status bar is code.\n\n"
            + "Switching it on adds the loader to delver.jar: two small files, the same loader the Delver HD app installs.\n"
            + "The untouched game is kept beside it as delver.jar.original, and none of the game's own code is changed.\n"
            + "With the loader in, any mod you switch on that has a \"java\" folder can run code on your PC.\n\n"
            + "This window closes and opens again while it does that. Delver must be closed.\n"
            + "A game update or Steam's \"verify integrity of game files\" takes the loader out again; this importer\n"
            + "offers to put it back the next time it opens.";

    /** Closes the window and lets the helper add the loader and open it again (see CodeMods). */
    private void switchCodeModsOn() {
        try {
            CodeMods.installAfterExit(gameDir);
        } catch (Exception ex) {
            say("Couldn't switch code mods on: " + ex.getMessage());
            return;
        }
        frame.dispose();
        System.exit(0);
    }

    /**
     * Once: offers Doom's status bar. Later, when it is on and a game update has taken the loader out, offers to
     * put the loader back. Also shows how the last switch went.
     */
    private void offerStatusBar() {
        String note = prefs.get(CodeMods.NOTE, null);
        if (note != null) {
            prefs.remove(CodeMods.NOTE);
            say(note);
            return;
        }
        if (System.getProperty("doomdelver.noprompt") != null) return;
        if (!prefs.getBoolean("askedStatusBar", false)) {
            prefs.putBoolean("askedStatusBar", true);
            int ok = JOptionPane.showConfirmDialog(frame, "Doom Delver can show a status bar laid out as Doom's, in Delver's own style (ammo, health, level,\n"
                    + "Doom's face, armour, keys and gold), in place of Delver's health bar. The face comes from a Doom\n"
                    + "game's WAD you own.\n\n"
                    + (CodeMods.installed(gameDir) ? "Code mods are already on in your Delver, so nothing else changes.\n\n" : LOADER_TEXT + "\n\n")
                    + "Turn Doom's status bar on? (You can change this any time with the \"Doom status bar\" box.)",
                    "Doom status bar", JOptionPane.YES_NO_OPTION);
            statusBar.setSelected(ok == JOptionPane.YES_OPTION);
            statusBarToggled(false);
            return;
        }
        if (statusBar.isSelected() && !CodeMods.installed(gameDir)) {
            int ok = JOptionPane.showConfirmDialog(frame, "Doom's status bar is on, but the code mod loader it needs is no longer in delver.jar\n"
                    + "(a game update or Steam's \"verify integrity of game files\" takes it out). Put it back?\n"
                    + "This window closes and opens again while it does that. Delver must be closed.",
                    "Doom status bar", JOptionPane.YES_NO_OPTION);
            if (ok == JOptionPane.YES_OPTION) switchCodeModsOn();
        }
    }

    private void texturesToggled() {
        if (textures.isSelected() && gameWad() == null) {
            int ok = JOptionPane.showConfirmDialog(frame, "A map's textures are taken from its own WAD when it has some. Most community maps use the\n"
                    + "textures of the Doom game they were made for: choose that game's WAD (doom.wad, doom2.wad, or\n"
                    + "Freedoom's) and they get those. The textures your maps use are copied into your My Maps folder.\n"
                    + "Nothing is uploaded or shared.", "Doom textures", JOptionPane.OK_CANCEL_OPTION);
            if (ok == JOptionPane.OK_OPTION) {
                JFileChooser chooser = new JFileChooser(prefs.get("lastFolder", null));
                chooser.setDialogTitle("Choose a Doom game's WAD to take textures from");
                chooser.setFileFilter(new FileNameExtensionFilter("Doom WAD files", "wad"));
                if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
                    prefs.put("gameWad", chooser.getSelectedFile().getAbsolutePath());
                }
            }
            if (gameWad() == null) say("No Doom game's WAD chosen: only maps whose own WAD has textures will get any.");
        }
        prefs.putBoolean("textures", textures.isSelected());
        settingChanged();
    }

    private void musicToggled() {
        if (music.isSelected() && gameWad() == null) {
            int ok = JOptionPane.showConfirmDialog(frame, "A map's music is converted from its own WAD when it has some. Most community maps use the music\n"
                    + "of the Doom game they were made for: choose that game's WAD (doom.wad, doom2.wad, or Freedoom's)\n"
                    + "and they get that. The music is played with this computer's MIDI instruments and saved in your\n"
                    + "My Maps folder, about 2.5 MB per minute of music. Nothing is uploaded or shared.", "Doom music", JOptionPane.OK_CANCEL_OPTION);
            if (ok == JOptionPane.OK_OPTION) {
                JFileChooser chooser = new JFileChooser(prefs.get("lastFolder", null));
                chooser.setDialogTitle("Choose a Doom game's WAD to take music from");
                chooser.setFileFilter(new FileNameExtensionFilter("Doom WAD files", "wad"));
                if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
                    prefs.put("gameWad", chooser.getSelectedFile().getAbsolutePath());
                }
            }
            if (gameWad() == null) say("No Doom game's WAD chosen: only maps whose own WAD has music will get any.");
        }
        prefs.putBoolean("music", music.isSelected());
        settingChanged();
    }

    /**
     * Doom's own sound effects are in the game's WAD (doom.wad, doom2.wad, Freedoom's), not in most
     * community maps. The first time the box is ticked, ask for one and copy its sounds into My Maps.
     */
    private void soundsToggled() {
        if (sounds.isSelected() && myMaps.soundCount() == 0) {
            int ok = JOptionPane.showConfirmDialog(frame, "Doom's sound effects are in a Doom game's own WAD (doom.wad, doom2.wad, or Freedoom's),\n"
                    + "not in most community maps. Choose one you own and its sounds are copied into your My Maps folder,\n"
                    + "for your imported maps to use. Nothing is uploaded or shared.", "Doom sounds", JOptionPane.OK_CANCEL_OPTION);
            Path from = null;
            if (ok == JOptionPane.OK_OPTION) {
                JFileChooser chooser = new JFileChooser(prefs.get("lastFolder", null));
                chooser.setDialogTitle("Choose a Doom game's WAD to take sounds from");
                chooser.setFileFilter(new FileNameExtensionFilter("Doom WAD files", "wad"));
                if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) from = chooser.getSelectedFile().toPath();
            }
            int taken = 0;
            if (from != null) {
                try {
                    taken = myMaps.addSounds(from);
                } catch (Exception ex) {
                    say("Couldn't read sounds from " + from.getFileName() + ": " + ex.getMessage());
                }
                if (taken == 0) say(from.getFileName() + " has no Doom sounds in it. A Doom game's own WAD does.");
            }
            if (taken == 0) {
                sounds.setSelected(false);
                return;
            }
            say(taken + " Doom sounds copied from " + from.getFileName() + ".");
            if (gameWad() == null) prefs.put("gameWad", from.toAbsolutePath().toString()); // its music is wanted too, if that is turned on
        }
        prefs.putBoolean("sounds", sounds.isSelected());
        showSoundCount();
        settingChanged();
    }

    private void updateAll() {
        int n = myMaps.slots().size();
        if (n == 0) return;
        int ok = JOptionPane.showConfirmDialog(frame, "Convert all " + n + " map(s) again from their WADs, with this version of the importer?\n"
                + "They keep their places and names. Do this after Doom Delver updates.", "Update all", JOptionPane.OK_CANCEL_OPTION);
        if (ok != JOptionPane.OK_OPTION) return;
        Converter.Options o = options();
        runInBackground("Converting " + n + " map(s) again...", n, () -> myMaps.updateAll(o, line -> {
            log(line);
            step();
        }));
    }

    private void addDelverLevel() {
        JFileChooser chooser = new JFileChooser(prefs.get("lastFolder", null));
        chooser.setFileFilter(new FileNameExtensionFilter("Delver levels (*.bin, *.dat)", "bin", "dat"));
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        File f = chooser.getSelectedFile();
        String name = JOptionPane.showInputDialog(frame, "Name to show under its picture:", f.getName().replaceFirst("\\.[^.]*$", ""));
        if (name == null || name.trim().isEmpty()) return;
        runInBackground("Adding " + f.getName() + "...", 1, () -> {
            myMaps.importDelverLevel(f.toPath(), name.trim(), this::log);
            myMaps.lastSummary = "Added \"" + name.trim() + "\".";
            return 1;
        });
    }

    private void renameSelected() {
        MyMaps.Slot s = slotList.getSelectedValue();
        if (s == null) {
            say("Select a map in My Maps first.");
            return;
        }
        String name = JOptionPane.showInputDialog(frame, "Name to show under its picture:", s.name);
        if (name == null || name.trim().isEmpty() || name.trim().equals(s.name)) return;
        try {
            myMaps.rename(s.number, name.trim());
            say("Renamed to \"" + name.trim() + "\".");
        } catch (IOException ex) {
            say("Couldn't rename: " + ex.getMessage());
        }
        refreshSlots();
    }

    private void moveSelected(boolean up) {
        MyMaps.Slot s = slotList.getSelectedValue();
        if (s == null) {
            say("Select a map in My Maps first.");
            return;
        }
        try {
            int now = myMaps.move(s.number, up);
            refreshSlots();
            for (int i = 0; i < slotModel.size(); i++) if (slotModel.get(i).number == now) slotList.setSelectedIndex(i);
            say(now == s.number ? "It is already at that end." : "Moved \"" + s.name + "\" to place " + now + ".");
        } catch (IOException ex) {
            say("Couldn't move it: " + ex.getMessage());
            refreshSlots();
        }
    }

    private void removeSelected() {
        List<MyMaps.Slot> chosen = slotList.getSelectedValuesList();
        if (chosen.isEmpty()) {
            say("Select one or more maps in My Maps first (Ctrl-click for several).");
            return;
        }
        int ok = JOptionPane.showConfirmDialog(frame, "Remove " + chosen.size() + " map(s) from My Maps? Their converted levels are deleted "
                + "(the original WADs are not touched).", "Remove maps", JOptionPane.OK_CANCEL_OPTION);
        if (ok != JOptionPane.OK_OPTION) return;
        try {
            for (MyMaps.Slot s : chosen) {
                myMaps.remove(s.number);
                log("Removed \"" + s.name + "\" (slot " + s.number + ").");
            }
            say("Removed " + chosen.size() + " map(s).");
        } catch (IOException ex) {
            say("Couldn't remove: " + ex.getMessage());
        }
        refreshSlots();
    }

    interface Job {
        int run() throws Exception;
    }

    private void step() {
        SwingUtilities.invokeLater(() -> progress.setValue(Math.min(progress.getMaximum(), progress.getValue() + 1)));
    }

    private void runInBackground(String start, int steps, Job job) {
        setBusy(true);
        say(start);
        progress.setMaximum(Math.max(1, steps));
        progress.setValue(0);
        progress.setVisible(true);
        myMaps.lastSummary = "";
        final int pastBefore = myMaps.pastGallery();
        new SwingWorker<Integer, Void>() {
            @Override
            protected Integer doInBackground() throws Exception {
                PrintStream old = System.out;
                System.setOut(new PrintStream(new LineSink(), true, "UTF-8")); // converter messages go to the log
                try {
                    return job.run();
                } finally {
                    System.setOut(old);
                }
            }

            @Override
            protected void done() {
                try {
                    get();
                    say((myMaps.lastSummary.isEmpty() ? "Done." : myMaps.lastSummary) + " Start a new game in Delver to see it.");
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    say("That didn't work: " + (cause.getMessage() != null ? cause.getMessage() : cause.toString()));
                }
                progress.setVisible(false);
                setBusy(false);
                refreshSlots();
                checkRunning();
                offerMapMenu(pastBefore);
            }
        }.execute();
    }

    private void setBusy(boolean busy) {
        importButton.setEnabled(!busy && wad != null);
        for (JButton b : busyButtons) b.setEnabled(!busy);
    }

    private void refreshSlots() {
        slotModel.clear();
        for (MyMaps.Slot s : myMaps.slots()) slotModel.addElement(s);
        int all = myMaps.slots().size(), past = myMaps.pastGallery();
        slotLabel.setText(past == 0 ? all + " map(s); the gallery has " + HubBuilder.MY_MAPS_SLOTS + " places, the map menu takes any number"
                : all + " map(s): " + (all - past) + " in the gallery, " + past + " more in the map menu (F1 in the game)");
    }

    /**
     * Maps past the gallery's last place are reached only from the map menu, which is code: says so, and
     * offers the loader if it isn't in. Asked when the first such map arrives, not at every import after it.
     */
    private void offerMapMenu(int pastBefore) {
        int past = myMaps.pastGallery();
        if (past == 0 || past <= pastBefore) return;
        if (CodeMods.installed(gameDir)) return; // the log has said where they are
        if (pastBefore > 0 || System.getProperty("doomdelver.noprompt") != null) {
            say(MyMaps.PAST_GALLERY + " Tick \"Doom status bar\" to switch them on.");
            return;
        }
        int ok = JOptionPane.showConfirmDialog(frame, "You now have more maps than the gallery has places for (" + HubBuilder.MY_MAPS_SLOTS + ").\n"
                + "The others are in Doom Delver's map menu, which opens in the map selector (F1) and lists\n"
                + "every map by its WAD. The menu is code, as is restarting a map when you die.\n\n"
                + LOADER_TEXT.substring(LOADER_TEXT.indexOf("Switching it on")) + "\n\nSwitch code mods on now?",
                "More maps than the gallery holds", JOptionPane.YES_NO_OPTION);
        if (ok == JOptionPane.YES_OPTION) switchCodeModsOn();
        else say(MyMaps.PAST_GALLERY + " Tick \"Doom status bar\" to switch them on later.");
    }

    /** The one line that says what just happened; it also goes to the details. */
    private void say(String line) {
        status.setText(line);
        log(line);
    }

    private void log(String line) {
        if (SwingUtilities.isEventDispatchThread()) {
            logText.append(line + "\n");
            logText.setCaretPosition(logText.getDocument().getLength());
        } else {
            SwingUtilities.invokeLater(() -> log(line));
        }
    }

    // ---------------------------------------------------------------- outside this window

    private static boolean windows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private ModSetup modSetup() {
        if (modSetup == null) {
            File home = home();
            modSetup = new ModSetup(gameDir, home == null ? null : home.getParentFile());
        }
        return modSetup;
    }

    /**
     * The line beside "Play Doom Delver": whether Delver is running (what is imported shows in a new game, and
     * its mods can only be switched while it is closed), and what playing would switch on or is missing.
     */
    private void checkRunning() {
        new SwingWorker<Object[], Void>() {
            @Override
            protected Object[] doInBackground() {
                return new Object[] {!modSetup().running().isEmpty(), modSetup().plan(wantedMods)};
            }

            @Override
            protected void done() {
                try {
                    Object[] got = get();
                    boolean on = (Boolean) got[0];
                    ModSetup.Plan p = (ModSetup.Plan) got[1];
                    List<String> turnOn = new ArrayList<>(), turnOff = new ArrayList<>();
                    for (ModSetup.Change c : p.changes) (c.on ? turnOn : turnOff).add(c.mod.title);
                    String line;
                    if (!p.missing.isEmpty()) line = "Missing: " + String.join(", ", shortNames(p.missing)) + ".";
                    else if (p.ready()) line = on ? "Delver is running: start a new game there to see changes." : "Mods are ready for Doom Delver.";
                    else {
                        if (p.hdFilterOff) turnOff.add("Delver HD's screen filter");
                        line = (on ? "Delver is running. " : "") + "Play switches on " + (turnOn.isEmpty() ? "nothing" : String.join(", ", turnOn))
                                + (turnOff.isEmpty() ? "" : "; off " + String.join(", ", turnOff)) + ".";
                    }
                    running.setText(line);
                    StringBuilder tip = new StringBuilder("<html>");
                    for (ModSetup.Change c : p.changes) tip.append(esc(c.toString())).append("<br>");
                    for (String m : p.missing) tip.append("Missing: ").append(esc(m)).append("<br>");
                    running.setToolTipText(tip.length() > 6 ? tip.append("</html>").toString() : null);
                } catch (Exception ex) {
                    running.setText(" ");
                }
            }
        }.execute();
    }

    /**
     * Delver's mods, as Doom Delver will have them: the ones it needs ticked and locked on, other copies of
     * Doom Delver locked off, the rest the player's to switch. Changes wait for Play, which makes them in
     * Delver's list (closing Delver first if it is running).
     */
    private void showMods() {
        javax.swing.JDialog dialog = new javax.swing.JDialog(frame, "Delver's mods for Doom Delver", true);
        JPanel rows = clear(null);
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            rows.removeAll();
            for (ModSetup.Entry e : modSetup().entries(wantedMods)) {
                JCheckBox box = new JCheckBox(e.mod.title, e.on);
                box.setOpaque(false);
                box.setForeground(e.locked == null ? TEXT : DIM);
                box.setFont(font(Font.PLAIN, 13f));
                box.setFocusPainted(false);
                box.setEnabled(e.locked == null);
                box.setToolTipText(e.mod.folder.getPath());
                box.addActionListener(a -> {
                    wantedMods.put(e.mod.key, box.isSelected());
                    fill[0].run();
                    checkRunning();
                });
                box.setAlignmentX(0f);
                rows.add(box);
                String where = e.mod.key.startsWith("mods/") ? "mods\\" + e.mod.folder.getName() : "Workshop";
                String note = e.locked == Boolean.TRUE ? "Needed: " + e.note : e.note;
                JLabel small = new JLabel("<html>" + esc(where) + (note == null ? "" : "&nbsp;&nbsp;&middot;&nbsp;&nbsp;" + esc(note)) + "</html>");
                small.setFont(font(Font.PLAIN, 11.5f));
                small.setForeground(e.locked == Boolean.TRUE ? ACCENT_HOT : DIM);
                small.setBorder(BorderFactory.createEmptyBorder(0, 26, 8, 0));
                small.setAlignmentX(0f);
                rows.add(small);
            }
            for (String m : modSetup().plan(wantedMods).missing) {
                JLabel gone = new JLabel("Missing: " + m);
                gone.setFont(font(Font.PLAIN, 12f));
                gone.setForeground(ACCENT_HOT);
                gone.setAlignmentX(0f);
                rows.add(gone);
            }
            rows.revalidate();
            rows.repaint();
        };
        fill[0].run();
        JPanel holder = clear(new BorderLayout());
        holder.add(rows, BorderLayout.NORTH);
        JScrollPane sp = scroll(holder);
        sp.getViewport().setBackground(CARD);
        sp.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setPreferredSize(new Dimension(560, 420));
        JLabel foot = new JLabel("<html><body style='width: 520px'>The mods Doom Delver needs stay on, and other copies of it stay off. "
                + "Your changes are made in Delver's list of mods when you press Play Doom Delver; Delver reads the list only as it starts. "
                + "Switching Delver HD off also switches off what its app made for it, and its screen filter.</body></html>");
        foot.setFont(font(Font.PLAIN, 12f));
        foot.setForeground(DIM);
        JPanel buttons = clear(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        JButton reset = new Flat("As Delver has them", false);
        reset.addActionListener(a -> {
            wantedMods.clear();
            fill[0].run();
            checkRunning();
        });
        JButton close = new Flat("Close", true);
        close.addActionListener(a -> dialog.dispose());
        buttons.add(reset);
        buttons.add(close);
        JPanel south = clear(new BorderLayout(0, 10));
        south.add(foot, BorderLayout.CENTER);
        south.add(buttons, BorderLayout.SOUTH);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(BACK);
        root.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
        root.add(titled("Delver's mods, top to bottom as it loads them", sp), BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);
        dialog.setContentPane(root);
        dialog.pack();
        dialog.setLocationRelativeTo(frame);
        dialog.setVisible(true);
    }

    private static List<String> shortNames(List<String> missing) {
        List<String> out = new ArrayList<>();
        for (String m : missing) out.add(m.contains(" (") ? m.substring(0, m.indexOf(" (")) : m);
        return out;
    }

    private static byte[] readAll(java.io.InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n; (n = in.read(buf)) > 0;) out.write(buf, 0, n);
        return out.toByteArray();
    }

    /**
     * Gets Delver ready for Doom Delver and starts it: closes it first if it is running (after asking), switches
     * on the mods Doom Delver needs in its list of mods, and starts it through Steam.
     */
    private void play() {
        java.util.Map<String, Boolean> chosen = new java.util.LinkedHashMap<>(wantedMods);
        setBusy(true);
        new SwingWorker<String, String>() {
            @Override
            protected String doInBackground() throws Exception {
                ModSetup setup = modSetup();
                List<Long> game = setup.running();
                if (!game.isEmpty()) {
                    int[] answer = {JOptionPane.NO_OPTION};
                    SwingUtilities.invokeAndWait(() -> answer[0] = JOptionPane.showConfirmDialog(frame,
                            "Delver is running. Close it so its mods can be set up for Doom Delver?\n"
                                    + "Delver reads its list of mods only as it starts. Progress in the run going on now may be lost.",
                            "Play Doom Delver", JOptionPane.YES_NO_OPTION));
                    if (answer[0] != JOptionPane.YES_OPTION) return "Delver was left running; nothing was changed.";
                    publish("Closing Delver...");
                    setup.stop(game, false);
                    for (int i = 0; i < 40 && !setup.running().isEmpty(); i++) Thread.sleep(500);
                    game = setup.running();
                    if (!game.isEmpty()) {
                        SwingUtilities.invokeAndWait(() -> answer[0] = JOptionPane.showConfirmDialog(frame,
                                "Delver hasn't closed. End it now?", "Play Doom Delver", JOptionPane.YES_NO_OPTION));
                        if (answer[0] != JOptionPane.YES_OPTION) return "Delver is still running; nothing was changed.";
                        setup.stop(game, true);
                        for (int i = 0; i < 20 && !setup.running().isEmpty(); i++) Thread.sleep(500);
                        if (!setup.running().isEmpty()) return "Delver couldn't be closed; close it, then press Play again.";
                    }
                }
                ModSetup.Plan p = setup.plan(chosen);
                if (p.doomDelver == null) return "Doom Delver isn't among Delver's mods: subscribe to it on the Steam Workshop.";
                setup.apply(p);
                SwingUtilities.invokeLater(wantedMods::clear); // Delver's list now says the same
                for (ModSetup.Change c : p.changes) publish("Delver's mods: " + c);
                if (p.hdFilterOff) publish("Delver's options: post processing off (it was set to Delver HD's filter, which only Delver HD has)");
                for (String m : p.missing) publish("Missing: " + m);
                setup.launch();
                return (p.changes.isEmpty() && !p.hdFilterOff ? "Delver's mods were already set up." : "Set Delver up for Doom Delver.")
                        + " Starting Delver" + (setup.workshop() != null ? " through Steam" : "") + "... start a New Game there."
                        + (p.missing.isEmpty() ? "" : " Some mods it needs are missing; see the details.");
            }

            @Override
            protected void process(List<String> lines) {
                for (String l : lines) log(l);
            }

            @Override
            protected void done() {
                try {
                    say(get());
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    say("Couldn't get Delver ready: " + (cause.getMessage() != null ? cause.getMessage() : cause.toString()));
                }
                setBusy(false);
                checkRunning();
            }
        }.execute();
    }

    /**
     * Leaves a launcher in the My Maps folder, which Steam's "Browse local files" for Delver leads to
     * (mods, then DoomDelver-MyMaps). It starts the importer where it is now, so it follows mod updates.
     */
    private void writeLauncher() {
        File home = home();
        if (home == null || !windows()) return;
        File bat = new File(home, "Import Maps.bat");
        if (!bat.exists()) return;
        try {
            myMaps.dir.mkdirs();
            Files.write(new File(myMaps.dir, "Import Maps.bat").toPath(),
                    ("@echo off\r\nrem Starts the Doom Delver importer, which lives in the Doom Delver mod's importer folder.\r\n"
                            + "call \"" + bat.getAbsolutePath() + "\" %*\r\n").getBytes(StandardCharsets.ISO_8859_1));
        } catch (IOException ignored) {
            // a convenience only
        }
    }

    /** Asks once, the first time the importer runs, whether to add shortcuts. */
    private void offerShortcut() {
        // -Ddoomdelver.noprompt is for automated runs of the window.
        if (!windows() || home() == null || System.getProperty("doomdelver.noprompt") != null || prefs.getBoolean("askedShortcut", false)) return;
        prefs.putBoolean("askedShortcut", true);
        int ok = JOptionPane.showConfirmDialog(frame, "Add a \"Doom Delver - Import Maps\" shortcut to the desktop and the Start menu,\n"
                + "so this is easy to find next time?", "Shortcut", JOptionPane.YES_NO_OPTION);
        if (ok == JOptionPane.YES_OPTION) makeShortcuts(false);
    }

    /** Desktop and Start menu shortcuts to the importer's launcher (Windows). */
    private void makeShortcuts(boolean report) {
        File home = home();
        File bat = home == null ? null : new File(home, "Import Maps.bat");
        if (!windows() || bat == null || !bat.exists()) {
            if (report) say("Shortcuts can only be made on Windows, from the importer's own folder.");
            return;
        }
        String target = bat.getAbsolutePath().replace("'", "''"), folder = home.getAbsolutePath().replace("'", "''");
        String script = "$w = New-Object -ComObject WScript.Shell; "
                + "foreach ($d in @([Environment]::GetFolderPath('Desktop'), [Environment]::GetFolderPath('Programs'))) { "
                + "$s = $w.CreateShortcut((Join-Path $d 'Doom Delver - Import Maps.lnk')); "
                + "$s.TargetPath = '" + target + "'; $s.WorkingDirectory = '" + folder + "'; $s.WindowStyle = 7; "
                + "$s.Description = 'Add Doom maps to Doom Delver'; $s.Save() }";
        try {
            Process p = new ProcessBuilder("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", script).redirectErrorStream(true).start();
            readAll(p.getInputStream());
            say(p.waitFor() == 0 ? "Added a shortcut to the desktop and the Start menu." : "Couldn't add the shortcut.");
        } catch (Exception ex) {
            say("Couldn't add the shortcut: " + ex.getMessage());
        }
    }

    /** Collects printed output into whole lines for the log. */
    private final class LineSink extends OutputStream {
        private final StringBuilder line = new StringBuilder();

        @Override
        public void write(int b) {
            if (b == '\n') {
                String s = line.toString().replace("\r", "");
                line.setLength(0);
                if (!s.trim().isEmpty()) log(s);
            } else {
                line.append((char) b);
            }
        }
    }
}
