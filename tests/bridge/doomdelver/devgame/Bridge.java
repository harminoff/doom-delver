package doomdelver.devgame;

/** In the test copy (tools\test-tools.ps1 -Port): the dev game's server, so that maps can be walked and looked at. */
public final class Bridge implements Runnable {
    @Override
    public void run() {
        String port = System.getenv("DOOMDELVER_TEST_PORT");
        if (port != null) DevServer.start(Integer.parseInt(port));
    }
}
