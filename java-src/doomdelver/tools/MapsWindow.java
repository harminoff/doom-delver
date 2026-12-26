package doomdelver.tools;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.utils.Align;
import com.interrupt.dungeoneer.gfx.GlRenderer;
import harminoff.modtools.Job;
import harminoff.modtools.ToolWindow;

import java.io.File;

/**
 * What Doom Delver's windows share: the work that is going on, shown in whichever of them is open, and a map's picture
 * beside the window. (Mod Tools' windows have no row for a picture.)
 */
abstract class MapsWindow extends ToolWindow {
    /** The work this window shows: the one it started, or one it found going on. */
    protected Job job = Work.running();
    private int seen = Work.ended;
    private File pictured;
    private Texture texture;
    private Table frame;

    protected MapsWindow(String title) {
        super(title);
    }

    protected final boolean busy() {
        return Work.running() != null;
    }

    protected final void work(Runnable done, String... what) {
        job = Work.start(done, what);
        rebuild();
    }

    /** In build(): how the work goes, or what came of it. */
    protected final void jobRow() {
        if (job != null) job(job);
    }

    /** For a hint: why a button can't be used, or what it does. */
    protected final String unlessBusy(String hint) {
        return busy() ? "Wait until the work that is going on has ended." : hint;
    }

    @Override
    public void resume() {
        super.resume();
        Job now = Work.running();
        if (now != null) job = now;
        rebuild();   // the window that was over this one may have changed what it shows
    }

    @Override
    protected void everyFrame(float delta) {
        if (seen != Work.ended) {
            seen = Work.ended;
            if (job != null && job.state() == Job.State.DONE && Work.brief(job)) {
                say(job.message());   // a line of words is enough, and the window keeps its room
                job = null;
            }
            rebuild();
        }
        place();
    }

    /**
     * Shows a picture on the left of the window, which makes room for it; null for none. In build().
     *
     * @param painting it is one of the gallery's: its left quarter is for the painting's wooden frame, and left out
     */
    protected final void picture(File file, boolean painting) {
        if (file != null && !file.isFile()) file = null;
        align = file == null ? Align.center : Align.right;
        if (stageTable != null) stageTable.align(align);   // the game puts the window in its place before this is known
        if (file == null ? pictured == null : file.equals(pictured)) return;
        forget();
        if (file == null) return;
        pictured = file;
        texture = new Texture(new FileHandle(file));
        // Making it bound it: the game is told nothing is bound, so it binds its own again.
        Gdx.gl.glBindTexture(GL20.GL_TEXTURE_2D, 0);
        GlRenderer.clearBoundTexture();
        int left = painting ? texture.getWidth() / 4 : 0;
        frame = new Table();
        frame.setTouchable(Touchable.disabled);
        frame.setBackground(background);
        frame.add(new Image(new TextureRegion(texture, left, 0, texture.getWidth() - left, texture.getHeight()))).expand().fill();
    }

    /** Three wide to four high, in the middle of the room the window leaves; not at all where that is too little. */
    private void place() {
        if (frame == null) return;
        if (frame.getStage() != ui) ui.addActor(frame);
        float room = ui.getWidth() - 340f - 30f, wide = Math.min(room - 6f, 170f), high = (wide - 22f) * 4f / 3f + 22f;
        frame.setVisible(wide >= 60f);
        frame.setBounds((float) Math.floor((room - wide) / 2f), (float) Math.floor((ui.getHeight() - high) / 2f), (float) Math.floor(wide), (float) Math.floor(high));
    }

    /** A picture that is made anew under the same name is read again. */
    protected final void forget() {
        pictured = null;
        if (frame != null) frame.remove();
        frame = null;
        if (texture != null) texture.dispose();
        texture = null;
    }

    @Override
    protected void onClosed() {
        forget();
    }
}
