package doomdelver.tools;

import com.badlogic.gdx.Gdx;

/** The mods Doom Delver needs: whether they are there, and on. */
public final class ModsWindow extends MapsWindow {
    /** Something was switched that Delver only takes in when it starts. */
    private boolean restart;

    public ModsWindow() {
        super("The mods Doom Delver needs");
    }

    @Override
    protected void build() {
        about("All other mods are yours to switch, under Mods on the main menu.");
        boolean off = Mods.myMapsOff();
        for (String[] mod : Mods.NEEDED) {
            Mods.State state = Mods.state(mod[0]);
            off |= state == Mods.State.OFF;
            heading(mod[1]);
            if (state == Mods.State.ON) text("It is on. Doom Delver has " + mod[2] + " from it.").good();
            else if (state == Mods.State.OFF) text("It is off. Doom Delver has " + mod[2] + " from it.").bad();
            else {
                text("It is not there. Doom Delver has " + mod[2] + " from it. Subscribe to it on the Steam Workshop. Then close Delver and start it again.").bad();
                button("Its page in Steam", () -> Gdx.net.openURI("steam://url/CommunityFilePage/" + mod[0]));
            }
        }
        heading("My Maps");
        if (!Work.myMaps().isDirectory()) text("It is made when you import your first map.");
        else if (Mods.myMapsOff()) text("It is off, so the maps you imported are not in the game.").bad();
        else text("It is on. It holds the maps you imported.").good();
        if (off) {
            gap();
            button("Switch them on", () -> {
                Mods.switchOn();
                say("They are on, from the next game you start or go on with.");
                rebuild();
            });
        }
        if (!Mods.otherCopies().isEmpty()) {
            heading("Another copy of Doom Delver");
            for (String mod : Mods.otherCopies()) text(mod + " is on as well. The two get in each other's way.").bad();
            button("Switch the other off", () -> {
                Mods.switchOthersOff();
                restart = true;
                rebuild();
            });
        }
        if (Mods.strayFilter()) {
            heading("The screen filter");
            text("It is set to Delver HD's, and Delver HD is off: the game is drawn in magenta.").bad();
            button("Switch the filter off", () -> {
                Mods.filterOff();
                rebuild();
            });
        }
        if (restart) {
            gap();
            text("Close Delver and start it again.").bad();
        }
    }
}
