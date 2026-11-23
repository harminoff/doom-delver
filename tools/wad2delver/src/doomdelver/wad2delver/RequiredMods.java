package doomdelver.wad2delver;

/**
 * Steam Workshop mods that Doom Delver uses content from at runtime. Players must subscribe to them too
 * (list them as required items on the Workshop page). Nothing from them is copied into this mod: it only
 * refers to their sprite sheets, animations and monsters by name.
 */
final class RequiredMods {
    static final class Mod {
        final String workshopId, title, usedFor;

        Mod(String workshopId, String title, String usedFor) {
            this.workshopId = workshopId;
            this.title = title;
            this.usedFor = usedFor;
        }
    }

    static final Mod[] ALL = {
            new Mod("892124048", "Guns!", "gun and ammo sprites and the gun firing animation (sprite sheet example_guns)"),
            new Mod("2806440139", "Enemy Pack Mod", "the hell knight, spectre and mancubus monsters"),
    };

    private RequiredMods() {}
}
