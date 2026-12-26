package doomdelver.tools;

import harminoff.modtools.ButtonsRow;

import java.util.ArrayList;
import java.util.List;

/**
 * One of the player's maps. Moving it is shown at once and done when the window closes, in one go however far it went:
 * each move changes the files of every map it passes.
 */
public final class MapWindow extends MapsWindow {
    private final List<Integer> order = new ArrayList<Integer>();
    private final int slot;
    private Work.Slot map;
    private String name;
    private boolean moved;

    MapWindow(int slot) {
        super("My Maps");
        this.slot = slot;
        for (Work.Slot s : Work.slots()) {
            order.add(s.number);
            if (s.number == slot) map = s;
        }
        name = map == null ? "" : map.name;
    }

    @Override
    protected void build() {
        if (map == null) {
            text("This map is not there any more.");
            return;
        }
        title(map.name);
        picture(map.picture(), true);
        boolean free = !busy();
        int place = order.indexOf(slot);
        text("From " + map.source + ".").dim();
        jobRow();

        field("Name", name, text -> name = text).most(40).entered(this::rename).hint("It is on the sign under the map's picture, and in the menus.");
        button("Keep this name", this::rename).enabled(free).hint(unlessBusy("It is on the sign under the map's picture, and in the menus."));

        gap();
        boolean hangs = (moved ? place + 1 : slot) <= MyMapsWindow.GALLERY;
        text("Place " + (place + 1) + " of " + order.size() + (hangs ? ". It hangs in the gallery." : ". It is past the gallery's room: in the map menu only."));
        ButtonsRow move = buttons().add("Up", () -> move(place - 1)).add("Down", () -> move(place + 1)).add("First", () -> move(0)).add("Last", () -> move(order.size() - 1));
        move.enabled(free && order.size() > 1).hint(unlessBusy("Its new place is kept when you leave this window."));

        gap();
        button("Update it", () -> work(this::forget, "update", String.valueOf(slot))).enabled(free && map.fromWad && !moved)
                .hint(!map.fromWad ? "It was not made from a WAD, or from one that is not known any more." : moved ? "Leave this window first: the map has a new place."
                        : unlessBusy("Converts it again from its WAD, with the settings as they are now."));
        button("Remove it", () -> ask("Remove " + map.name + " from the game?", "Remove", () -> {
            Work.start(null, "remove", String.valueOf(slot));
            close();
        })).enabled(free && !moved).hint(moved ? "Leave this window first: the map has a new place." : unlessBusy("The WAD it came from stays where it is."));
    }

    private void rename() {
        String to = name.trim();
        if (to.isEmpty() || busy()) return;
        map.name = to;
        work(null, "rename", String.valueOf(slot), to);
    }

    private void move(int place) {
        if (place < 0 || place >= order.size()) return;
        order.remove((Integer) slot);
        order.add(place, slot);
        moved = true;
        rebuild();
    }

    @Override
    protected void onClosed() {
        super.onClosed();
        if (!moved) return;
        moved = false;
        List<String> what = new ArrayList<String>();
        what.add("order");
        for (int s : order) what.add(String.valueOf(s));
        Work.start(null, what.toArray(new String[0]));
    }
}
