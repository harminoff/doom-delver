package doomdelver.menu;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.InputListener;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.interrupt.dungeoneer.overlays.OverlayManager;
import com.interrupt.dungeoneer.overlays.WindowOverlay;
import com.interrupt.dungeoneer.ui.UiSkin;

import java.util.Locale;

/**
 * The screen between maps, as Doom's: the map just finished, its kills, items, secrets and time, and the map
 * that comes next. It is one of the game's own menu windows and holds the game still while it is up, so the
 * map selector behind it does nothing until the player goes on. What happens then is {@link Menu}'s to see
 * to, once the window is gone, however it went.
 */
final class Intermission extends WindowOverlay {
    private final String name, next;
    private final Tally.Result tally;
    private boolean leave;
    private String text = "";

    Intermission(String name, Tally.Result tally, String next) {
        this.name = name == null ? "" : name;
        this.tally = tally;
        this.next = next;
    }

    @Override
    public void onShow() {
        super.onShow();
        ui.addListener(new InputListener() {
            @Override
            public boolean keyDown(InputEvent event, int keycode) {
                if (keycode == Input.Keys.ESCAPE || keycode == Input.Keys.BACK || keycode == Input.Keys.SPACE) leave = true;
                return false;
            }
        });
        gamepadSelectionIndex = 0;
    }

    @Override
    public void tick(float delta) {
        if (leave) {
            leave = false;
            OverlayManager.instance.remove(this);
            Menu.goOn(); // at once, before the map selector runs a frame
            return;
        }
        super.tick(delta);
    }

    @Override
    public Table makeContent() {
        Skin skin = UiSkin.getSkin();
        buttonOrder.clear();
        buttonLabels.clear();
        Label.LabelStyle style = skin.get(Label.LabelStyle.class);
        StringBuilder said = new StringBuilder(name).append(" finished");

        Table content = new Table();
        Label title = new Label(name.toUpperCase(Locale.ROOT), style);
        title.setAlignment(1);
        content.add(title).colspan(2).align(1).minWidth(180f).row();
        Label done = new Label("FINISHED", style);
        done.setAlignment(1);
        done.setColor(0.8f, 0.2f, 0.2f, 1f);
        content.add(done).colspan(2).align(1).padBottom(10f).row();

        if (tally.monsters > 0) row(content, style, said, "Kills", Tally.Result.percent(tally.kills, tally.monsters) + "%");
        if (tally.items > 0) row(content, style, said, "Items", Tally.Result.percent(tally.picked, tally.items) + "%");
        if (tally.secrets > 0) row(content, style, said, "Secrets", Tally.Result.percent(tally.found, tally.secrets) + "%");
        row(content, style, said, "Time", tally.time());

        if (next != null && !next.isEmpty()) {
            Label entering = new Label("Entering " + next.toUpperCase(Locale.ROOT), style);
            entering.setAlignment(1);
            entering.setColor(0.7f, 0.7f, 0.7f, 1f);
            content.add(entering).colspan(2).align(1).padTop(10f).row();
            said.append(" | Entering ").append(next);
        }
        TextButton go = new TextButton(" Continue ", skin.get(TextButton.TextButtonStyle.class));
        go.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                leave = true;
            }
        });
        buttonOrder.add(go);
        content.add(go).colspan(2).align(1).padTop(10f);
        text = said.append(" | Continue").toString();
        return content;
    }

    private static void row(Table content, Label.LabelStyle style, StringBuilder said, String what, String value) {
        content.add(new Label(what, style)).align(8).padRight(30f).padBottom(3f);
        content.add(new Label(value, style)).align(16).padBottom(3f).row();
        said.append(" | ").append(what).append(' ').append(value);
    }

    /** For the dev game's tools: what the window says. */
    String describe() {
        return text;
    }

    /** For the dev game's tools: goes on, as its button does. */
    void goOn() {
        leave = true;
    }
}
