package doomdelver.wad2delver;

import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiMessage;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Receiver;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Synthesizer;
import javax.sound.midi.Track;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;

/**
 * Doom's music for an imported map, from a WAD the player owns. None ships with the mod.
 *
 * Doom's music is a score (a MUS or MIDI lump), not recorded sound, and Delver plays recordings. So the
 * importer plays the score itself, with the software synthesizer that comes with Java and this computer's
 * own MIDI instruments, and writes what it hears as a WAV file into the My Maps mod.
 *
 * A level's music is named by the warp that leads into it (Game.warpToLevel copies TriggeredWarp.music to
 * Level.music), and every way into a slot's level is one of the hub's hidden warps. So the hub names a
 * fixed file per slot ({@link #track}); a slot without that file is simply silent.
 *
 * With Doom music off, that file holds one of Delver's own dungeon tracks instead ({@link #delver}): the
 * hub's warps can't be told to name anything else, and the game reads a ".wav" as a WAV whatever is in it.
 */
final class Music {
    /** Mono, 22 kHz: about 2.6 MB a minute. The game's WAV reader takes 16-bit PCM only. */
    private static final float RATE = 22050f;
    /** Longest track written, in seconds. */
    private static final double LONGEST = 600;
    /** Part of {@link #stamp}: raise it when the rendering changes, so tracks are made again. */
    private static final String VERSION = "1";

    private Music() {
    }

    /** A slot's track as Level.music names it: relative to audio/music. */
    static String track(int slot) {
        return String.format("doomdelver/mymaps-%02d.wav", slot);
    }

    /** A slot's track, relative to the mod folder. */
    static String file(int slot) {
        return "audio/music/" + track(slot);
    }

    /**
     * Delver's own dungeon music: the tracks its four dungeon themes name (generator/.../section.dat in
     * delver.jar), in the order the dungeon goes down. Slots take them in turn.
     */
    private static final String[] DELVER = {"01_call_of_adventure", "02_descending", "03_shimmering_caves", "04_swords_and_skulls",
            "Nathan-1", "Nathan-3", "Nathan-2", "Nathan-4"};

    /** Which of Delver's tracks a slot plays when it has no Doom music. */
    static String delverTrack(int slot) {
        return DELVER[Math.floorMod(slot - 1, DELVER.length)];
    }

    /** A slot's {@link MyMaps.Slot#music} when it plays one of Delver's tracks. */
    static String delverStamp(String track) {
        return "delver-" + track + "-" + VERSION;
    }


    /** Where one of Delver's tracks is kept as a WAV, relative to the mod folder: once, however many slots play it. */
    static String delverFile(String track) {
        return "audio/music/doomdelver/delver-" + track + ".wav";
    }

    /** Every track {@link #delverTrack} can name. */
    static String[] delverTracks() {
        return DELVER.clone();
    }

    /**
     * Writes one of Delver's own tracks as a WAV like the Doom ones (mono, 22 kHz). The game has its music as
     * MP3 in delver.jar, which the importer runs with, and brings its own MP3 reader. Returns the length in seconds.
     *
     * @throws IOException with a reason for the player, if the track isn't there or can't be read
     */
    static double delver(String track, File out) throws IOException {
        java.io.ByteArrayOutputStream mono = new java.io.ByteArrayOutputStream(8 << 20);
        int rate = 0;
        try (java.io.InputStream in = Music.class.getClassLoader().getResourceAsStream("audio/music/" + track + ".mp3")) {
            if (in == null) throw new IOException("the game has no " + track + ".mp3");
            javazoom.jl.decoder.Bitstream bits = new javazoom.jl.decoder.Bitstream(new java.io.BufferedInputStream(in));
            javazoom.jl.decoder.MP3Decoder decoder = new javazoom.jl.decoder.MP3Decoder();
            javazoom.jl.decoder.OutputBuffer buffer = null;
            int channels = 0, step = 1;
            byte[] frame = new byte[4];
            while (mono.size() < LONGEST * RATE * 2) {
                javazoom.jl.decoder.Header header = bits.readFrame();
                if (header == null) break;
                if (buffer == null) {
                    channels = header.mode() == javazoom.jl.decoder.Header.SINGLE_CHANNEL ? 1 : 2;
                    rate = header.getSampleRate();
                    step = Math.max(1, Math.round(rate / RATE)); // 44.1 kHz becomes 22.05
                    buffer = new javazoom.jl.decoder.OutputBuffer(channels, false);
                    decoder.setOutputBuffer(buffer);
                }
                try {
                    decoder.decodeFrame(header, bits);
                } catch (Exception skipped) {
                    // a damaged frame: the game's own player carries on past it too
                }
                bits.closeFrame();
                int length = buffer.reset();
                byte[] pcm = buffer.getBuffer();
                // Every "step" sample frames become one sample: their mean, over the channels as well.
                int size = channels * 2 * step;
                for (int i = 0; i + size <= length; i += size) {
                    int sum = 0;
                    for (int j = 0; j < size; j += 2) sum += (short) ((pcm[i + j] & 0xff) | (pcm[i + j + 1] << 8));
                    int v = sum / (channels * step);
                    frame[0] = (byte) v;
                    frame[1] = (byte) (v >> 8);
                    mono.write(frame, 0, 2);
                }
            }
            if (buffer != null) rate /= step;
        } catch (IOException ex) {
            throw ex;
        } catch (Exception | LinkageError ex) {
            throw new IOException("the game's " + track + ".mp3 can't be read (" + ex + ")");
        }
        byte[] pcm = mono.toByteArray();
        if (pcm.length < 2 * RATE || rate <= 0) throw new IOException("the game's " + track + ".mp3 has no sound in it");
        writeWav(pcm, rate, out);
        return pcm.length / 2 / (double) rate;
    }

    /** Writes 16-bit mono samples as a WAV file the game's reader takes. */
    private static void writeWav(byte[] pcm, int rate, File out) throws IOException {
        ByteBuffer wav = ByteBuffer.allocate(44 + pcm.length).order(ByteOrder.LITTLE_ENDIAN);
        wav.put("RIFF".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(36 + pcm.length);
        wav.put("WAVEfmt ".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(16);
        wav.putShort((short) 1).putShort((short) 1).putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16);
        wav.put("data".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(pcm.length).put(pcm);
        out.getParentFile().mkdirs();
        // Not written over: the file there may be one of Delver's tracks, which other slots share.
        Files.deleteIfExists(out.toPath());
        Files.write(out.toPath(), wav.array());
    }

    /** A music lump found for a map. */
    static final class Found {
        final String lump;
        final byte[] data;
        /** True if it came from the game's WAD, false if the map's own WAD has it. */
        final boolean fromGame;

        Found(String lump, byte[] data, boolean fromGame) {
            this.lump = lump;
            this.data = data;
            this.fromGame = fromGame;
        }

        /** Tells one rendering from another: the lump's contents and how it was rendered. */
        String stamp() {
            CRC32 crc = new CRC32();
            crc.update(data);
            return Long.toHexString(crc.getValue()) + "-" + data.length + "-" + VERSION;
        }
    }

    private static final String[] DOOM2 = {"RUNNIN", "STALKS", "COUNTD", "BETWEE", "DOOM", "THE_DA", "SHAWN", "DDTBLU", "IN_CIT", "DEAD",
            "STLKS2", "THEDA2", "DOOM2", "DDTBL2", "RUNNI2", "DEAD2", "STLKS3", "ROMERO", "SHAWN2", "MESSAG",
            "COUNT2", "DDTBL3", "AMPIE", "THEDA3", "ADRIAN", "MESSG2", "ROMER2", "TENSE", "SHAWN3", "OPENIN", "EVIL", "ULTIMA"};
    /** Episode 4 has no music of its own: E4M1 to E4M9 play these. */
    private static final String[] EPISODE4 = {"E3M4", "E3M2", "E3M3", "E1M5", "E2M7", "E2M4", "E2M6", "E2M5", "E1M9"};

    /** The lumps that may hold a map's music, by Doom's own naming (and Heretic's), most likely first. */
    static List<String> lumpNames(String mapName) {
        List<String> names = new ArrayList<>();
        String m = mapName.toUpperCase(Locale.ROOT);
        if (m.matches("E\\dM\\d")) {
            names.add("D_" + m);
            if (m.charAt(1) == '4') names.add("D_" + EPISODE4[Math.max(1, m.charAt(3) - '0') - 1]);
            names.add("MUS_" + m);
        } else if (m.matches("MAP\\d\\d")) {
            int n = Integer.parseInt(m.substring(3));
            if (n >= 1 && n <= DOOM2.length) names.add("D_" + DOOM2[n - 1]);
        }
        return names;
    }

    /** The music of a map: its own WAD's if it has some under Doom's name for it, else the game's. Null if neither has. */
    static Found find(Wad mapWad, Wad gameWad, String mapName) {
        for (int pass = 0; pass < 2; pass++) {
            Wad wad = pass == 0 ? mapWad : gameWad;
            if (wad == null || (pass == 1 && wad == mapWad)) continue;
            for (String name : lumpNames(mapName)) {
                int at = -1;
                for (int i = 0; i < wad.lumps.size(); i++) if (wad.lumps.get(i).name.equals(name)) at = i; // the last one wins, as in Doom
                if (at < 0 || wad.lumps.get(at).size < 8) continue;
                ByteBuffer b = wad.lumpData(at);
                byte[] data = new byte[b.remaining()];
                b.get(data);
                return new Found(name, data, pass == 1);
            }
        }
        return null;
    }

    /** What kind of music a lump holds, for telling the player why one can't be converted. */
    static String kind(byte[] d) {
        if (d.length >= 4 && d[0] == 'M' && d[1] == 'U' && d[2] == 'S' && d[3] == 0x1a) return "MUS";
        if (d.length >= 4 && d[0] == 'M' && d[1] == 'T' && d[2] == 'h' && d[3] == 'd') return "MIDI";
        if (d.length >= 4 && d[0] == 'O' && d[1] == 'g' && d[2] == 'g' && d[3] == 'S') return "OGG";
        if (d.length >= 3 && ((d[0] == 'I' && d[1] == 'D' && d[2] == '3') || ((d[0] & 0xff) == 0xff && (d[1] & 0xe0) == 0xe0))) return "MP3";
        return "an unknown format";
    }

    /**
     * Plays a MUS or MIDI lump into a WAV file. Returns the track's length in seconds.
     *
     * @throws IOException with a reason for the player, if the lump or this Java can't be used
     */
    static double render(byte[] lump, File out) throws IOException {
        String kind = kind(lump);
        Sequence sequence;
        try {
            if (kind.equals("MUS")) sequence = fromMus(lump);
            else if (kind.equals("MIDI")) sequence = MidiSystem.getSequence(new ByteArrayInputStream(lump));
            else throw new IOException("it is in " + kind + ", which the importer doesn't convert (MUS and MIDI only)");
        } catch (IOException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IOException("its " + kind + " data can't be read (" + ex.getMessage() + ")");
        }

        AudioFormat format = new AudioFormat(RATE, 16, 1, true, false);
        Synthesizer synth = null;
        byte[] pcm;
        try {
            synth = MidiSystem.getSynthesizer();
            // Java's software synthesizer can play into a stream instead of the speakers. That is not part of
            // the public interface, so it is reached by name.
            AudioInputStream stream = (AudioInputStream) synth.getClass()
                    .getMethod("openStream", AudioFormat.class, java.util.Map.class).invoke(synth, format, null);
            double seconds = Math.min(LONGEST, send(sequence, synth.getReceiver()));
            if (seconds < 1) throw new IOException("it has no notes");
            pcm = new byte[(int) ((seconds + 0.3) * RATE) * 2];
            int got = 0;
            while (got < pcm.length) {
                int n = stream.read(pcm, got, pcm.length - got);
                if (n <= 0) break;
                got += n;
            }
        } catch (IOException ex) {
            throw ex;
        } catch (Exception ex) {
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            throw new IOException("this Java can't play MIDI into a file (" + cause + ")");
        } finally {
            if (synth != null) synth.close();
        }

        // As loud as it goes without clipping, and a short fade at the end so the loop doesn't click.
        ByteBuffer samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
        int count = pcm.length / 2, peak = 1;
        for (int i = 0; i < count; i++) peak = Math.max(peak, Math.abs(samples.getShort(i * 2)));
        if (peak < 50) throw new IOException("it came out silent");
        float gain = 29000f / peak;
        int fade = (int) (RATE * 0.05f);
        for (int i = 0; i < count; i++) {
            float v = samples.getShort(i * 2) * gain;
            if (i >= count - fade) v *= (count - 1 - i) / (float) fade;
            samples.putShort(i * 2, (short) Math.max(-32768, Math.min(32767, Math.round(v))));
        }

        writeWav(pcm, (int) RATE, out);
        return count / (double) RATE;
    }

    /** Hands every event of a score to the synthesizer, stamped with its time. Returns the score's length in seconds. */
    private static double send(Sequence sequence, Receiver receiver) {
        Track[] tracks = sequence.getTracks();
        int[] next = new int[tracks.length];
        boolean beats = sequence.getDivisionType() == Sequence.PPQ;
        double perQuarter = 500000, micros = 0;
        long lastTick = 0;
        while (true) {
            int from = -1;
            MidiEvent event = null;
            for (int t = 0; t < tracks.length; t++) {
                if (next[t] >= tracks[t].size()) continue;
                MidiEvent e = tracks[t].get(next[t]);
                if (event == null || e.getTick() < event.getTick()) {
                    event = e;
                    from = t;
                }
            }
            if (event == null) break;
            next[from]++;
            long tick = event.getTick();
            if (beats) micros += (tick - lastTick) * perQuarter / sequence.getResolution();
            else micros = tick * 1000000.0 / sequence.getDivisionType() / sequence.getResolution();
            lastTick = tick;
            if (micros > LONGEST * 1e6) break;
            MidiMessage message = event.getMessage();
            if (message instanceof MetaMessage) {
                MetaMessage meta = (MetaMessage) message;
                byte[] d = meta.getData();
                if (beats && meta.getType() == 0x51 && d.length >= 3) perQuarter = ((d[0] & 0xff) << 16) | ((d[1] & 0xff) << 8) | (d[2] & 0xff);
            } else {
                receiver.send(message, (long) micros);
            }
        }
        return micros / 1e6;
    }

    /** usage: Music WAD MAP OUT.wav  (renders one map's music, for trying it out) */
    public static void main(String[] args) throws Exception {
        Found found = find(Wad.read(java.nio.file.Paths.get(args[0])), null, args[1]);
        if (found == null) throw new IOException("no music for " + args[1] + " (looked for " + lumpNames(args[1]) + ")");
        long start = System.currentTimeMillis();
        double seconds = render(found.data, new File(args[2]));
        System.out.printf(Locale.ROOT, "%s (%s): %.1f s of music, rendered in %.1f s%n", found.lump, kind(found.data), seconds,
                (System.currentTimeMillis() - start) / 1000.0);
    }

    /** MUS controllers 1 to 9 as MIDI controllers; 0 is the instrument. */
    private static final int[] CONTROLLERS = {0, 0, 1, 7, 10, 11, 91, 93, 64, 67};

    /**
     * Doom's MUS score as a MIDI one. MUS is MIDI packed smaller: 140 ticks a second, percussion on channel
     * 15, a note's volume given only when it changes.
     */
    private static Sequence fromMus(byte[] d) throws Exception {
        ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
        int length = b.getShort(4) & 0xffff, at = b.getShort(6) & 0xffff;
        int end = Math.min(d.length, at + length);
        Sequence sequence = new Sequence(Sequence.PPQ, 70); // 70 ticks a beat at 120 beats a minute
        Track track = sequence.createTrack();
        for (int c = 0; c < 16; c++) track.add(new MidiEvent(new ShortMessage(ShortMessage.CONTROL_CHANGE, c, 7, 100), 0));
        int[] volume = new int[16];
        java.util.Arrays.fill(volume, 127);
        long tick = 0;
        while (at < end) {
            int head = d[at++] & 0xff, type = (head >> 4) & 7, mus = head & 15;
            int channel = mus == 15 ? 9 : mus < 9 ? mus : mus + 1;
            ShortMessage m = null;
            if (type == 0) {
                m = new ShortMessage(ShortMessage.NOTE_OFF, channel, d[at++] & 0x7f, 0);
            } else if (type == 1) {
                int note = d[at++] & 0xff;
                if ((note & 0x80) != 0) volume[channel] = d[at++] & 0x7f;
                m = new ShortMessage(ShortMessage.NOTE_ON, channel, note & 0x7f, volume[channel]);
            } else if (type == 2) {
                int bend = d[at++] & 0xff;
                m = new ShortMessage(ShortMessage.PITCH_BEND, channel, (bend & 1) << 6, bend >> 1);
            } else if (type == 3) {
                int what = d[at++] & 0x7f;
                int controller = what == 10 ? 120 : what == 11 ? 123 : what == 12 ? 126 : what == 13 ? 127 : what == 14 ? 121 : -1;
                if (controller >= 0) m = new ShortMessage(ShortMessage.CONTROL_CHANGE, channel, controller, 0);
            } else if (type == 4) {
                int what = d[at++] & 0x7f, value = d[at++] & 0x7f;
                if (what == 0) m = new ShortMessage(ShortMessage.PROGRAM_CHANGE, channel, value, 0);
                else if (what < CONTROLLERS.length) m = new ShortMessage(ShortMessage.CONTROL_CHANGE, channel, CONTROLLERS[what], value);
            } else if (type == 6) {
                break;
            } else if (type == 7) {
                at++;
            }
            if (m != null) track.add(new MidiEvent(m, tick));
            if ((head & 0x80) != 0) {
                int delay = 0, part;
                do {
                    part = d[at++] & 0xff;
                    delay = delay * 128 + (part & 0x7f);
                } while ((part & 0x80) != 0 && at < end);
                tick += delay;
            }
        }
        track.add(new MidiEvent(new MetaMessage(0x2f, new byte[0], 0), tick));
        return sequence;
    }
}
