package doomdelver.tools;

import harminoff.modtools.FilePicker;

import java.io.File;

/**
 * How imported maps look and sound: Doom's own, or Delver's. How they play is Doom's either way. The sprites, the
 * sounds and the status bar are files of My Maps, brought up to date when the window closes; the rest is part of a map
 * when it is made.
 */
public final class SettingsWindow extends MapsWindow {
    private static final String[][] LIGHTING = {
            {"Moody", "pools", "Pools of light, and shadow between them."},
            {"As in Doom", "sectors", "Each room as bright as it is in Doom."},
            {"Bright", "even", "Everything fully lit."}};
    /** Something changed that My Maps has to be told of, or that only maps made from now on have. */
    private boolean atOnce, inMaps;

    public SettingsWindow() {
        super("How maps look and sound");
    }

    @Override
    protected void build() {
        about("These change how maps look and sound. How they play is Doom's either way.");
        jobRow();
        File game = Settings.gameWad();
        heading("Where Doom's own look and sound come from");
        if (game == null) {
            String was = Settings.get("gameWad", "");
            text(was.isEmpty() ? "No Doom game's WAD is chosen." : "It is not there any more: " + was);
        } else {
            text(game.getPath());
        }
        button(game == null ? "Choose a Doom game's WAD" : "Choose another", this::chooseGame).enabled(!busy())
                .hint(unlessBusy("One you own: doom.wad, doom2.wad or Freedoom's. What your maps use is copied from it into My Maps, and stays on this computer."));

        heading("Look");
        int light = 0;
        String[] names = new String[LIGHTING.length];
        for (int i = 0; i < LIGHTING.length; i++) {
            names[i] = LIGHTING[i][0];
            if (LIGHTING[i][1].equals(Settings.get("lighting", "pools"))) light = i;
        }
        choice("Lighting", names, light, i -> {
            Settings.set("lighting", LIGHTING[i][1]);
            inMaps = true;
            rebuild();
        }).hint(LIGHTING[light][2]);
        tick("textures", "Doom textures", "Floors, ceilings, walls, liquids and the sky are Doom's. Off, the nearest of Delver's.");
        tick("thinWalls", "Thin walls (new: expect odd spots)", "With Doom textures: walls and window frames thinner than a tile are drawn at their own thickness.");
        tick("sprites", "Doom item sprites", "Ammo, small bonuses, power-ups, keys, barrels and decorations look as in Doom. Guns stay Delver's.");
        tick("monsters", "Doom monster sprites", "Doom's monsters look as in Doom. They behave the same either way.");
        tick("statusBar", "Doom status bar", "Laid out as Doom's, with Doom's face, in place of Delver's health bar. From the next game you start or go on with.");
        tick("names", "Doom map names", "A map is called by its own name where that is known, such as Hangar, and not E1M1.");
        heading("Sound");
        tick("sounds", "Doom sounds", "Monsters, guns, doors and lifts sound as in Doom.");
        tick("music", "Doom music", "Each map plays its own music, or the Doom game's. Off, Delver's dungeon music.");

        if (inMaps && !Work.slots().isEmpty()) {
            gap();
            text("Maps you have already are to be updated for this.");
            button("Update all my maps", () -> {
                inMaps = false;
                atOnce = false;
                work(null, "update");
            }).enabled(!busy()).hint(unlessBusy("Converts every map again from its WAD. It takes a few seconds for each."));
        }
    }

    private void tick(String key, String text, String hint) {
        boolean open = !key.equals("thinWalls") || Settings.on("textures");
        tickBox(text, Settings.on(key), on -> {
            Settings.set(key, String.valueOf(on));
            if (key.equals("sprites") || key.equals("monsters") || key.equals("sounds") || key.equals("statusBar")) atOnce = true;
            boolean more = key.equals("textures") || !inMaps && !key.equals("statusBar") && !Work.slots().isEmpty();
            if (!key.equals("statusBar")) inMaps = true;
            if (on && Settings.gameWad() == null && !key.equals("names")) say("Choose a Doom game's WAD as well, at the top: it comes from there.");
            if (more) rebuild();
        }).enabled(open).hint(open ? hint : "It needs Doom textures.");
    }

    private void chooseGame() {
        FilePicker.file("Choose a Doom game's WAD", "wad").remember("doomdelver-maps").then(file -> {
            Settings.set("gameWad", file.getPath());
            atOnce = false;
            inMaps = true;
            work(null, "settings");
        }).open();
    }

    @Override
    protected void onClosed() {
        super.onClosed();
        if (atOnce && (Work.myMaps().isDirectory() || Settings.gameWad() != null)) Work.start(null, "settings");
        atOnce = false;
    }
}
