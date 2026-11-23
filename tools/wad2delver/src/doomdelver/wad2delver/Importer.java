package doomdelver.wad2delver;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The Doom Delver importer: a small window for players to add maps to their My Maps mod ({@link MyMaps}).
 * It runs on Delver's own Java with delver.jar on the class path (see the importer's "Import Maps.bat"),
 * so nothing else needs installing.
 *
 * usage: Importer [DELVER_FOLDER]
 */
public final class Importer {
    private final File gameDir;
    private final MyMaps myMaps;

    private final JFrame frame = new JFrame("Doom Delver - Import Maps");
    private final JTextField wadField = new JTextField();
    private final DefaultListModel<String> mapModel = new DefaultListModel<>();
    private final JList<String> mapList = new JList<>(mapModel);
    private final JTextArea aboutText = new JTextArea();
    private final JComboBox<String> skill = new JComboBox<>(new String[] {"easy", "medium", "hard"});
    private final JCheckBox things = new JCheckBox("Monsters, items and set pieces", true);
    private final JButton importButton = new JButton("Import selected maps");
    private final DefaultListModel<MyMaps.Slot> slotModel = new DefaultListModel<>();
    private final JList<MyMaps.Slot> slotList = new JList<>(slotModel);
    private final JLabel slotLabel = new JLabel();
    private final JTextArea logText = new JTextArea(6, 60);
    private Path wad;

    Importer(File gameDir) {
        this.gameDir = gameDir;
        this.myMaps = new MyMaps(MyMaps.inGame(gameDir));
        build();
        refreshSlots();
    }

    public static void main(String[] args) {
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
        SwingUtilities.invokeLater(() -> new Importer(game).frame.setVisible(true));
    }

    /** The folder holding the delver.jar we were started with. */
    private static File findGameDir() {
        try {
            return new File(com.interrupt.dungeoneer.game.Game.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParentFile();
        } catch (Exception ex) {
            return null;
        }
    }

    JFrame frame() {
        return frame;
    }

    private void build() {
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        // 1. Pick a WAD.
        JPanel pick = new JPanel(new BorderLayout(6, 6));
        pick.add(new JLabel("WAD file:"), BorderLayout.WEST);
        wadField.setEditable(false);
        pick.add(wadField, BorderLayout.CENTER);
        JButton browse = new JButton("Choose WAD...");
        browse.addActionListener(e -> chooseWad());
        pick.add(browse, BorderLayout.EAST);
        JLabel note = new JLabel("<html><body style='width: 620px'>Converts community-made Doom maps and your own (PWAD files, classic Doom format). "
                + "Game data files (IWADs) are refused. If you share maps converted from someone else's WAD, "
                + "check the author's terms shown below.</html>");
        note.setFont(note.getFont().deriveFont(Font.PLAIN, note.getFont().getSize2D() - 1f));
        JPanel top = new JPanel(new BorderLayout(4, 4));
        top.add(pick, BorderLayout.NORTH);
        top.add(note, BorderLayout.SOUTH);

        // 2. Its maps and text file.
        mapList.setVisibleRowCount(10);
        JPanel maps = titled("Maps (Ctrl-click to pick)", new JScrollPane(mapList));
        maps.setPreferredSize(new Dimension(230, 280));
        maps.setMinimumSize(new Dimension(180, 100));
        aboutText.setEditable(false);
        aboutText.setLineWrap(false);
        aboutText.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        JPanel about = titled("About this WAD (its text file)", new JScrollPane(aboutText));
        JSplitPane wadSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, maps, about);
        wadSplit.setResizeWeight(0.3);
        wadSplit.setPreferredSize(new Dimension(860, 280));

        // 3. Options and import.
        JPanel options = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        options.add(new JLabel("Doom skill:"));
        skill.setSelectedItem("medium");
        options.add(skill);
        options.add(things);
        importButton.setEnabled(false);
        importButton.addActionListener(e -> importSelected());
        options.add(importButton);
        JButton delver = new JButton("Add a DelvEdit level...");
        delver.addActionListener(e -> addDelverLevel());
        options.add(delver);

        // 4. What's in My Maps.
        JPanel slots = new JPanel(new BorderLayout(4, 4));
        slotList.setVisibleRowCount(6);
        JScrollPane slotScroll = new JScrollPane(slotList);
        slotScroll.setPreferredSize(new Dimension(860, 130));
        slotScroll.setMinimumSize(new Dimension(200, 110));
        slots.add(slotScroll, BorderLayout.CENTER);
        JPanel slotBar = new JPanel(new BorderLayout(6, 0));
        slotBar.add(slotLabel, BorderLayout.CENTER);
        JButton remove = new JButton("Remove selected");
        remove.addActionListener(e -> removeSelected());
        slotBar.add(remove, BorderLayout.EAST);
        slots.add(slotBar, BorderLayout.SOUTH);
        JPanel mine = titled("My Maps (" + myMaps.dir + ")", slots);

        logText.setEditable(false);
        logText.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        JPanel log = titled("Log", new JScrollPane(logText));

        JPanel middle = new JPanel();
        middle.setLayout(new BoxLayout(middle, BoxLayout.Y_AXIS));
        wadSplit.setAlignmentX(0f);
        options.setAlignmentX(0f);
        mine.setAlignmentX(0f);
        middle.add(wadSplit);
        middle.add(Box.createVerticalStrut(6));
        middle.add(options);
        middle.add(Box.createVerticalStrut(6));
        middle.add(mine);

        root.add(top, BorderLayout.NORTH);
        root.add(middle, BorderLayout.CENTER);
        root.add(log, BorderLayout.SOUTH);
        frame.setContentPane(root);
        frame.setSize(new Dimension(900, 720));
        frame.setLocationRelativeTo(null);
        log("Imported maps go into a separate mod, " + MyMaps.FOLDER + ", so updates to Doom Delver never touch them.");
        log("In the game, use the MY MAPS board in the map selector to play them (start a new game after importing).");
    }

    private static JPanel titled(String title, java.awt.Component c) {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createTitledBorder(title));
        p.add(c, BorderLayout.CENTER);
        return p;
    }

    private void chooseWad() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("Doom WAD files (*.wad)", "wad"));
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        Path p = chooser.getSelectedFile().toPath();
        openWad(p);
    }

    void openWad(Path p) {
        mapModel.clear();
        aboutText.setText("");
        importButton.setEnabled(false);
        wad = null;
        wadField.setText(p.toString());
        try {
            if (Wad.peekType(p).equals("IWAD")) {
                log(p.getFileName() + " is an IWAD, a game's own data file. Only community-made maps and your own can be imported.");
                return;
            }
            Wad w = Wad.read(p);
            List<String> names = w.mapNames();
            if (names.isEmpty()) {
                log(p.getFileName() + " has no maps.");
                return;
            }
            for (String n : names) mapModel.addElement(n);
            mapList.setSelectionInterval(0, names.size() - 1);
            aboutText.setText(textFile(p));
            aboutText.setCaretPosition(0);
            wad = p;
            importButton.setEnabled(true);
            String title = Main.titleFromTextFile(p);
            log("Opened " + p.getFileName() + (title != null ? " (\"" + title + "\")" : "") + ": " + names.size() + " map(s).");
        } catch (IOException ex) {
            log("Couldn't read " + p.getFileName() + ": " + ex.getMessage());
        }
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
            log("Select at least one map.");
            return;
        }
        if (chosen.size() > myMaps.freeSlots()) {
            log("Only " + myMaps.freeSlots() + " free slot(s): the first ones selected will be imported.");
        }
        Converter.Options o = new Converter.Options();
        o.skill = Main.parseSkill((String) skill.getSelectedItem());
        o.things = things.isSelected();
        Path target = wad;
        runInBackground("Importing " + chosen.size() + " map(s) from " + target.getFileName() + "...",
                () -> myMaps.importWad(target, chosen, o, this::log));
    }

    private void addDelverLevel() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("Delver levels (*.bin, *.dat)", "bin", "dat"));
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        File f = chooser.getSelectedFile();
        String name = JOptionPane.showInputDialog(frame, "Name to show in the MY MAPS menu:",
                f.getName().replaceFirst("\\.[^.]*$", ""));
        if (name == null || name.trim().isEmpty()) return;
        runInBackground("Adding " + f.getName() + "...", () -> {
            myMaps.importDelverLevel(f.toPath(), name.trim(), this::log);
            return 1;
        });
    }

    private void removeSelected() {
        List<MyMaps.Slot> chosen = slotList.getSelectedValuesList();
        if (chosen.isEmpty()) return;
        int ok = JOptionPane.showConfirmDialog(frame, "Remove " + chosen.size() + " map(s) from My Maps? Their converted levels are deleted "
                + "(the original WADs are not touched).", "Remove maps", JOptionPane.OK_CANCEL_OPTION);
        if (ok != JOptionPane.OK_OPTION) return;
        try {
            for (MyMaps.Slot s : chosen) {
                myMaps.remove(s.number);
                log("Removed \"" + s.name + "\" (slot " + s.number + ").");
            }
        } catch (IOException ex) {
            log("Couldn't remove: " + ex.getMessage());
        }
        refreshSlots();
    }

    interface Job {
        int run() throws Exception;
    }

    private void runInBackground(String start, Job job) {
        importButton.setEnabled(false);
        log(start);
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
                    log("Done. Start a new game in Delver to see the changes in the MY MAPS menu.");
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    log("Failed: " + (cause.getMessage() != null ? cause.getMessage() : cause.toString()));
                }
                importButton.setEnabled(wad != null);
                refreshSlots();
            }
        }.execute();
    }

    private void refreshSlots() {
        slotModel.clear();
        for (MyMaps.Slot s : myMaps.slots()) slotModel.addElement(s);
        slotLabel.setText(myMaps.slots().size() + " map(s), " + myMaps.freeSlots() + " free slot(s) of " + HubBuilder.MY_MAPS_SLOTS);
    }

    private void log(String line) {
        if (SwingUtilities.isEventDispatchThread()) {
            logText.append(line + "\n");
            logText.setCaretPosition(logText.getDocument().getLength());
        } else {
            SwingUtilities.invokeLater(() -> log(line));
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
                if (!s.trim().isEmpty()) log("  " + s.trim());
            } else {
                line.append((char) b);
            }
        }
    }
}
