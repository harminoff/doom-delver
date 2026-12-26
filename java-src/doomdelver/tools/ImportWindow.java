package doomdelver.tools;

import harminoff.modtools.ButtonsRow;
import harminoff.modtools.FilePicker;
import harminoff.modtools.Job;
import harminoff.modtools.ListRow;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

/** Doom's maps into Delver: choose a WAD, choose its maps, import. */
public final class ImportWindow extends MapsWindow {
    /** What the work found in the WAD that is open; null while none is. */
    private Properties look;
    private String[] maps;
    private boolean[] taken;
    private int shown;
    private File chosen;
    /** An import was started from here: the window shows how it goes, and what then. */
    private boolean importing;

    public ImportWindow() {
        super("Import Doom maps");
        importing = job != null;
    }

    private static File lookFolder() {
        return new File(System.getProperty("java.io.tmpdir"), "doomdelver-look").getAbsoluteFile();
    }

    @Override
    protected void build() {
        about("Any Doom WAD you own: a game's own, one made by others, or yours. Imported maps stay on this computer.");
        if (importing) importing();
        else if (look != null) maps();
        else start();
    }

    private void mods() {
        if (Mods.allOn()) return;
        text("Doom Delver needs mods that are not switched on.").bad();
        button("See which", () -> new ModsWindow().open());
    }

    // ---- Before a WAD is chosen

    private void start() {
        picture(null, false);
        mods();
        text("Choose a Doom WAD, or a .zip or .pk3 that holds one, and its maps are made into levels for Delver. Each comes at "
                + "three difficulties and as a roguelike, and you pick in the game.");
        text("Before you share maps made from somebody else's WAD, read its text file for the author's terms.").dim();
        jobRow();
        button("Choose a file", this::choose).enabled(!busy()).hint(unlessBusy("A .wad, .zip or .pk3."));
        button("Import a whole folder", this::folder).enabled(!busy()).hint(unlessBusy("Every map of every .wad, .zip and .pk3 in a folder, one after the other."));
        button("How maps look and sound", () -> new SettingsWindow().open()).hint("Doom's own textures, sprites, sounds and music, or Delver's.");
    }

    private void choose() {
        FilePicker.file("Choose a WAD, .zip or .pk3", "wad", "zip", "pk3").remember("doomdelver-maps").then(this::read).open();
    }

    private void read(File file) {
        chosen = file;
        look = null;
        forget();   // the pictures of the next WAD have the names of these
        work(this::opened, "look", file.getPath(), lookFolder().getPath());
    }

    private void opened() {
        Properties found = new Properties();
        try (InputStream in = Files.newInputStream(new File(lookFolder(), "look.properties").toPath())) {
            found.load(in);
        } catch (Exception problem) {
            throw new IllegalStateException("what was found in " + chosen + " can't be read", problem);
        }
        maps = found.getProperty("maps").split("\n");
        taken = new boolean[maps.length];
        Arrays.fill(taken, true);
        shown = 0;
        look = found;
        job = null;
        rebuildFromTop();
    }

    private void folder() {
        FilePicker.folder("Choose a folder of WADs").remember("doomdelver-maps").then(folder -> {
            importing = true;
            work(null, "folder", folder.getPath());
        }).open();
    }

    // ---- The maps of a WAD

    private void maps() {
        picture(new File(lookFolder(), "map-" + shown + ".png"), false);
        mods();
        File wad = new File(look.getProperty("wad"));
        String title = look.getProperty("title");
        Set<String> here = new HashSet<String>();
        for (Work.Slot slot : Work.slots()) here.add(slot.source.toLowerCase(Locale.ROOT));
        int count = 0, again = 0;
        for (int i = 0; i < maps.length; i++) {
            if (!taken[i]) continue;
            count++;
            if (isHere(here, wad, i)) again++;
        }
        text(title == null ? wad.getName() : title + " (" + wad.getName() + ")").good();
        text(count + " of " + maps.length + (maps.length == 1 ? " map" : " maps") + " to import."
                + (again == 0 ? "" : again == 1 ? " 1 is in My Maps already, and is replaced." : " " + again + " are in My Maps already, and are replaced."));
        if (Settings.wantsGameWad() && Settings.gameWad() == null && !isGame()) {
            text("The settings ask for Doom's look or sound, and no Doom game's WAD is chosen there to take it from.").bad();
        }
        ListRow list = list(0);
        for (int i = 0; i < maps.length; i++) {
            final int map = i;
            String name = look.getProperty("name." + i);
            list.item(name == null ? maps[i] : maps[i] + "  " + name, isHere(here, wad, i) ? "in My Maps" : "", taken[i], () -> {
                taken[map] = !taken[map];
                shown = map;
                rebuild();
            }).about(taken[i] ? "It is imported. Press to leave it out." : "It is left out. Press to import it.");
        }
        choice("Picture of", maps, shown, map -> {
            shown = map;
            rebuild();
        }).hint("The map from above, as Doom's automap draws it. Green is where you start.");
        ButtonsRow row = buttons();
        row.add("All", () -> take(true)).add("None", () -> take(false));
        File text = new File(lookFolder(), "text.txt");
        if (text.isFile()) row.add("Its text file", () -> new TextWindow(wad.getName(), text).open()).about("What its author says of it, and what may be done with it.");
        row.add("Another file", this::choose);
        final int number = count;
        footButton("Settings", () -> new SettingsWindow().open()).hint("How maps look and sound: Doom's own textures, sprites, sounds and music, or Delver's.");
        footButton(number == 1 ? "Import 1 map" : "Import " + number + " maps", this::importThem).enabled(number > 0 && !busy())
                .hint(unlessBusy(number == 0 ? "Choose a map first." : "It takes a few seconds for each map."));
    }

    private boolean isHere(Set<String> here, File wad, int map) {
        return here.contains((wad.getName() + " " + maps[map]).toLowerCase(Locale.ROOT));
    }

    /** A Doom game's own WAD, which has all of Doom's look and sound itself. */
    private boolean isGame() {
        return look.getProperty("game", "").equals("true");
    }

    private void take(boolean all) {
        Arrays.fill(taken, all);
        rebuild();
    }

    private void importThem() {
        // The first game's WAD that is imported is where later maps take Doom's look and sound from.
        if (isGame() && Settings.gameWad() == null) Settings.set("gameWad", look.getProperty("wad"));
        List<String> what = new ArrayList<String>();
        what.add("import");
        what.add(look.getProperty("wad"));
        for (int i = 0; i < maps.length; i++) if (taken[i]) what.add(maps[i]);
        importing = true;
        work(null, what.toArray(new String[0]));
        rebuildFromTop();
    }

    // ---- While they are imported, and after

    private void importing() {
        picture(null, false);
        jobRow();
        if (busy()) {
            text("You can close this window, or play: the work goes on. It ends if Delver is closed.").dim();
            return;
        }
        if (job != null && job.state() == Job.State.STOPPED) text("The maps that were finished before that are in My Maps.");
        if (job != null && job.state() == Job.State.DONE) {
            gap();
            text("Your maps are in the game now. Start a new game, and they hang as pictures east of where you begin: walk into one. "
                    + "In a game you go on with, press F1 in the map selector: the map menu lists them.");
        }
        mods();
        gap();
        button("Import more maps", () -> {
            importing = false;
            look = null;
            job = null;
            rebuildFromTop();
        });
        button("My Maps", () -> new MyMapsWindow().open()).hint("The maps you have imported: their order, their names, and which to take away.");
    }

    @Override
    protected boolean onBack() {
        if (look == null || importing) return false;
        look = null;
        job = null;
        rebuildFromTop();
        return true;
    }
}
