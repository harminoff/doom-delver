package doomdelver.menu;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.InputListener;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.interrupt.dungeoneer.GameApplication;
import com.interrupt.dungeoneer.entities.triggers.TriggeredWarp;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.dungeoneer.overlays.WindowOverlay;
import com.interrupt.dungeoneer.ui.UiSkin;

import java.util.ArrayList;
import java.util.List;

/**
 * The map menu, as Doom's New Game: a campaign, a map in it, a skill. It is one of the game's own menu
 * windows, like its pause menu, so the mouse, the arrow keys with Enter, and a gamepad all work it as they
 * work that. Escape goes back a page, and from the first page closes it.
 *
 * Choosing a map takes the map selector's own warp into it.
 */
final class MapMenu extends WindowOverlay {
    private enum Page { MAIN, CAMPAIGNS, MAPS, SKILLS }

    /** More lines than this scroll. */
    private static final int LINES = 8;
    private static final int LONGEST = 40;

    private final List<MapList.Campaign> campaigns;
    /** The map played last and the skill it was played at (-1: it has none), for Continue; null: none. */
    private final MapList.Entry last;
    private final int lastSkill;

    private Page page = Page.MAIN;
    private MapList.Campaign campaign;
    private MapList.Entry entry;
    /** What a button asked for. Done at the start of the next tick, not inside the click that asked. */
    private Runnable next;
    private ScrollPane scroll;
    private Table lines;
    private Integer followed;
    private final List<String> labels = new ArrayList<String>();
    private final List<Runnable> actions = new ArrayList<Runnable>();
    private String heading = "";

    MapMenu(List<MapList.Campaign> campaigns, String lastLevel) {
        this.campaigns = campaigns;
        MapList.Entry found = null;
        int skill = -1;
        if (lastLevel != null) {
            for (MapList.Campaign c : campaigns) {
                for (MapList.Entry e : c.maps) {
                    if (e.single != null && lastLevel.equals(e.single.levelToLoad)) found = e;
                    for (int i = 0; i < e.skill.length; i++) {
                        if (e.skill[i] != null && lastLevel.equals(e.skill[i].levelToLoad)) {
                            found = e;
                            skill = i;
                        }
                    }
                }
            }
        }
        last = found;
        lastSkill = skill;
    }

    @Override
    public void onShow() {
        super.onShow();
        ui.addListener(new InputListener() {
            @Override
            public boolean keyDown(InputEvent event, int keycode) {
                if (keycode == Input.Keys.ESCAPE || keycode == Input.Keys.BACK) next = back();
                return false;
            }
        });
        gamepadSelectionIndex = 0;
    }

    @Override
    public void tick(float delta) {
        if (next != null) {
            Runnable what = next;
            next = null;
            what.run();
            if (!visible) return;
        }
        super.tick(delta);
        // Keep the line chosen with the keys or a gamepad in view.
        if (scroll != null && gamepadSelectionIndex != null && !gamepadSelectionIndex.equals(followed)
                && gamepadSelectionIndex < buttonOrder.size) {
            Actor chosen = buttonOrder.get(gamepadSelectionIndex);
            if (chosen.getParent() == lines) scroll.scrollTo(chosen.getX(), chosen.getY(), chosen.getWidth(), chosen.getHeight());
            followed = gamepadSelectionIndex;
        }
    }

    @Override
    public Table makeContent() {
        Skin skin = UiSkin.getSkin();
        labels.clear();
        actions.clear();
        buttonOrder.clear();
        buttonLabels.clear();
        scroll = null;
        followed = null;
        lines = new Table();
        Runnable back = null;
        switch (page) {
            case CAMPAIGNS:
                heading = "Choose a campaign";
                for (final MapList.Campaign c : campaigns) {
                    line(skin, c.name + "  (" + c.maps.size() + (c.maps.size() == 1 ? " map)" : " maps)"), new Runnable() {
                        @Override
                        public void run() {
                            campaign = c;
                            turnTo(Page.MAPS);
                        }
                    });
                }
                back = back();
                break;
            case MAPS:
                heading = campaign.name;
                for (final MapList.Entry e : campaign.maps) {
                    line(skin, e.name, new Runnable() {
                        @Override
                        public void run() {
                            entry = e;
                            if (e.hasSkills()) turnTo(Page.SKILLS);
                            else enter(e.single);
                        }
                    });
                }
                back = back();
                break;
            case SKILLS:
                heading = entry.name;
                for (int i = 0; i < entry.skill.length; i++) {
                    final TriggeredWarp warp = entry.skill[i];
                    if (warp == null) continue;
                    line(skin, MapList.SKILL_NAMES[i], new Runnable() {
                        @Override
                        public void run() {
                            enter(warp);
                        }
                    });
                }
                back = back();
                break;
            default:
                heading = "DOOM DELVER";
                if (last != null) {
                    final TriggeredWarp warp = lastSkill < 0 ? last.single : last.skill[lastSkill];
                    line(skin, "Continue: " + last.name + (lastSkill < 0 ? "" : " (" + MapList.SKILL_NAMES[lastSkill].toLowerCase() + ")"), new Runnable() {
                        @Override
                        public void run() {
                            enter(warp);
                        }
                    });
                }
                line(skin, "New game", new Runnable() {
                    @Override
                    public void run() {
                        if (campaigns.size() == 1) {
                            campaign = campaigns.get(0);
                            turnTo(Page.MAPS);
                        } else {
                            turnTo(Page.CAMPAIGNS);
                        }
                    }
                });
                line(skin, "Walk the gallery", back());
        }

        Table content = new Table();
        Label title = new Label(heading, skin.get(Label.LabelStyle.class));
        title.setAlignment(1);
        content.add(title).align(1).minWidth(180f).padBottom(8f).row();
        if (lines.getChildren().size > LINES) {
            lines.align(2);
            scroll = new ScrollPane(lines);
            scroll.setFadeScrollBars(false);
            content.add(scroll).fillX().expand().maxHeight(150f).row();
            ui.setScrollFocus(scroll);
            // The game's skin draws no scroll bar, so say there is more than shows.
            Label more = new Label(lines.getChildren().size + " in all: scroll for more", skin.get(Label.LabelStyle.class));
            more.setAlignment(1);
            more.setColor(0.7f, 0.7f, 0.7f, 1f);
            content.add(more).align(1).padTop(4f).row();
        } else {
            content.add(lines).fillX().row();
        }
        if (back != null) {
            TextButton button = button(skin, "Back", back);
            content.add(button).align(8).padTop(8f);
        }
        return content;
    }

    private void line(Skin skin, String text, Runnable action) {
        if (text.length() > LONGEST) text = text.substring(0, LONGEST - 3) + "...";
        lines.add(button(skin, text, action)).fillX().expandX().padBottom(1f).row();
    }

    private TextButton button(Skin skin, String text, final Runnable action) {
        TextButton button = new TextButton(" " + text + " ", skin.get(TextButton.TextButtonStyle.class));
        button.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                next = action;
            }
        });
        buttonOrder.add(button);
        labels.add(text);
        actions.add(action);
        return button;
    }

    private void turnTo(Page to) {
        page = to;
        makeLayout();
        gamepadSelectionIndex = 0;
        lastGamepadSelectionIndex = null;
    }

    /** Back a page; from the first page, out of the menu to walk the gallery. */
    private Runnable back() {
        return new Runnable() {
            @Override
            public void run() {
                if (page == Page.SKILLS) turnTo(Page.MAPS);
                else if (page == Page.MAPS && campaigns.size() > 1) turnTo(Page.CAMPAIGNS);
                else if (page != Page.MAIN) turnTo(Page.MAIN);
                else {
                    OverlayManager.instance.remove(MapMenu.this);
                    Game.ShowMessage("F1 opens the map menu", 4f);
                }
            }
        };
    }

    private void enter(TriggeredWarp warp) {
        OverlayManager.instance.remove(this);
        GameApplication.ShowLevelChangeScreen(warp);
    }

    /** For the dev game's tools: the page and its lines. */
    String describe() {
        StringBuilder out = new StringBuilder(heading);
        for (String label : labels) out.append(" | ").append(label);
        return out.toString();
    }

    /** For the dev game's tools: presses the first line whose text has this in it. False if none has. */
    boolean choose(String text) {
        for (int i = 0; i < labels.size(); i++) {
            if (labels.get(i).toLowerCase().contains(text.toLowerCase())) {
                next = actions.get(i);
                return true;
            }
        }
        return false;
    }
}
