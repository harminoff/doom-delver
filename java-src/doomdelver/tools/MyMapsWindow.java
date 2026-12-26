package doomdelver.tools;

import harminoff.modtools.FilePicker;
import harminoff.modtools.ListRow;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** The maps the player has imported, in the order they hang in the game. */
public final class MyMapsWindow extends MapsWindow {
    /** How many pictures the hub's gallery has room for (tools/wad2delver, HubBuilder.MY_MAPS_SLOTS). */
    static final int GALLERY = 30;
    /** Choosing which to remove. */
    private boolean removing;
    private final Set<Integer> marked = new TreeSet<Integer>();

    public MyMapsWindow() {
        super("My Maps");
    }

    @Override
    protected void build() {
        List<Work.Slot> slots = Work.slots();
        title(removing ? "My Maps: choose what to remove" : "My Maps");
        jobRow();
        if (slots.isEmpty()) {
            text("There are no maps of yours yet.");
            button("Import Doom maps", () -> new ImportWindow().open());
            addLevel();
            return;
        }
        about(slots.size() == 1 ? "1 map." : slots.size() + " maps, in the order they hang in the gallery."
                + (slots.size() > GALLERY ? " It has room for " + GALLERY + ": the others are in the map menu, F1 in the map selector." : ""));
        ListRow list = list(0);
        for (Work.Slot slot : slots) {
            if (removing) {
                list.item(slot.number + "  " + slot.name, slot.source, marked.contains(slot.number), () -> {
                    if (!marked.remove(slot.number)) marked.add(slot.number);
                    rebuild();
                });
            } else {
                list.item(slot.number + "  " + slot.name, slot.source, () -> new MapWindow(slot.number).open())
                        .about("Press to rename, move, update or remove it.");
            }
        }
        if (removing) {
            footButton(marked.size() == 1 ? "Remove 1 map" : "Remove " + marked.size() + " maps", this::remove).enabled(!marked.isEmpty() && !busy())
                    .hint(unlessBusy("Takes them out of the game. The WADs they came from stay where they are."));
            return;
        }
        buttons().add("Update all", this::updateAll).about(unlessBusy("Converts every map again from its WAD, with the settings as they are now. Do it after Doom Delver has been updated."))
                .add("Remove several", () -> {
                    removing = true;
                    rebuildFromTop();
                }).enabled(!busy());
        addLevel();
        footButton("Settings", () -> new SettingsWindow().open()).hint("How maps look and sound.");
    }

    private void addLevel() {
        button("Add a level made in DelvEdit", () -> FilePicker.file("Choose a level made in DelvEdit", "bin", "dat").remember("doomdelver-levels").then(file ->
                work(null, "level", file.getPath(), file.getName().replaceFirst("\\.[^.]*$", ""))).open())
                .enabled(!busy()).hint(unlessBusy("It gets a way back to the map selector beside its start. Give it a name afterwards."));
    }

    private void updateAll() {
        ask("Convert every map again from its WAD? It takes a few seconds for each. Names and places stay.", "Update all", () -> work(null, "update"));
    }

    private void remove() {
        ask(marked.size() == 1 ? "Remove 1 map from the game?" : "Remove " + marked.size() + " maps from the game?", "Remove", () -> {
            List<String> what = new ArrayList<String>();
            what.add("remove");
            for (int slot : marked) what.add(String.valueOf(slot));
            marked.clear();
            removing = false;
            work(null, what.toArray(new String[0]));
        });
    }

    @Override
    protected boolean onBack() {
        if (!removing) return false;
        removing = false;
        marked.clear();
        rebuildFromTop();
        return true;
    }
}
