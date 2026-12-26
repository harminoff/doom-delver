package doomdelver.tools;

import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Options;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** The mods Doom Delver needs, in the game's own list of mods. */
final class Mods {
    /** Steam's number, its name, and what Doom Delver has from it (tools/wad2delver, RequiredMods). */
    static final String[][] NEEDED = {
            {"892124048", "Guns!", "the guns and their ammo"},
            {"2806440139", "Enemy Pack Mod", "the hell knight, the spectre and the mancubus"}};

    enum State {ON, OFF, MISSING}

    private Mods() {
    }

    private static List<String> copies(String id) {
        List<String> found = new ArrayList<String>();
        for (String mod : Game.modManager.getAllMods()) if (new File(mod).getName().equals(id)) found.add(mod);
        return found;
    }

    static State state(String id) {
        List<String> copies = copies(id);
        for (String mod : copies) if (Game.modManager.checkIfModIsEnabled(mod)) return State.ON;
        return copies.isEmpty() ? State.MISSING : State.OFF;
    }

    static boolean allOn() {
        for (String[] mod : NEEDED) if (state(mod[0]) != State.ON) return false;
        return !myMapsOff();
    }

    static boolean myMapsOff() {
        return Work.myMaps().isDirectory() && !Game.modManager.checkIfModIsEnabled(Work.MY_MAPS);
    }

    /**
     * Switches on what is there. The three of them hold data and pictures only, which the game reads afresh when a game
     * is started, so this needs no new start of Delver.
     */
    static void switchOn() {
        for (String[] mod : NEEDED) {
            List<String> copies = copies(mod[0]);
            if (state(mod[0]) == State.OFF) Game.modManager.setEnabled(copies.get(copies.size() - 1), true);
        }
        if (myMapsOff()) Game.modManager.setEnabled(Work.MY_MAPS, true);
        Game.modManager.saveModsEnabledList();
        Work.tellTheGame();
    }

    /** Other copies of Doom Delver that are on as well: the game mixes the two. */
    static List<String> otherCopies() {
        List<String> others = new ArrayList<String>();
        String mine = real(Work.mod());
        for (String mod : Game.modManager.getAllMods()) {
            if (mod.equals(".") || !new File(mod, "importer/DoomDelverImporter.jar").isFile()) continue;
            if (Game.modManager.checkIfModIsEnabled(mod) && !real(new File(mod)).equals(mine)) others.add(mod);
        }
        return others;
    }

    static void switchOthersOff() {
        for (String mod : otherCopies()) Game.modManager.setEnabled(mod, false);
        Game.modManager.saveModsEnabledList();
        Game.modManager.refresh();
    }

    private static String real(File file) {
        try {
            return file.toPath().toRealPath().toString();
        } catch (IOException none) {
            return file.getAbsolutePath();
        }
    }

    /** The screen filter is Delver HD's, and Delver HD is off: the game can't find it and draws the screen magenta. */
    static boolean strayFilter() {
        if (!Options.instance.enablePostProcessing || !"post_filter_HD".equalsIgnoreCase(Options.instance.postProcessFilter)) return false;
        for (String mod : Game.modManager.modsFound) if (new File(mod, "java/hddelver/Main.class").isFile()) return false;
        return true;
    }

    static void filterOff() {
        Options.instance.enablePostProcessing = false;
        Options.saveOptions();
    }
}
