package doomdelver.wad2delver;

import com.interrupt.dungeoneer.tiles.Tile;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

/** Top-down PNG of the converted tiles (coloured by floor height) with the original Doom lines on top. */
public final class Preview {
    public static void write(DoomMap map, Converter.Result r, File out) throws IOException {
        int scale = Math.max(4, Math.min(24, 1400 / Math.max(r.width, r.height)));
        BufferedImage img = new BufferedImage(r.width * scale, r.height * scale, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(24, 24, 28));
        g.fillRect(0, 0, img.getWidth(), img.getHeight());

        float minF = Float.MAX_VALUE, maxF = -Float.MAX_VALUE;
        for (Tile t : r.level.tiles) {
            if (t == null || t.renderSolid) continue;
            minF = Math.min(minF, t.floorHeight);
            maxF = Math.max(maxF, t.floorHeight);
        }

        for (int y = 0; y < r.height; y++) {
            for (int x = 0; x < r.width; x++) {
                Tile t = r.level.tiles[x + y * r.width];
                if (t == null || t.renderSolid) continue; // rock (solid tiles only carry wall textures)
                float k = maxF > minF ? (t.floorHeight - minF) / (maxF - minF) : 0.5f;
                boolean reach = r.reachableMask == null || r.reachableMask[x + y * r.width];
                boolean doomReach = r.doomReachableMask != null && r.doomReachableMask[x + y * r.width];
                // Reachable tiles are bright. Red: a Doom player could reach it but the conversion can't (a loss).
                // Dimmed: not reachable in Doom either (decoration, sky, closets).
                if (reach) g.setColor(Color.getHSBColor(0.62f - 0.5f * k, 0.55f, 0.85f));
                else if (doomReach) g.setColor(new Color(200, 60, 60));
                else g.setColor(Color.getHSBColor(0.62f - 0.5f * k, 0.35f, 0.38f));
                int px = x * scale, py = y * scale;
                Path2D.Float shape = new Path2D.Float();
                switch (t.tileSpaceType) {
                    case OPEN_NW: tri(shape, px, py, px + scale, py, px, py + scale); break;
                    case OPEN_NE: tri(shape, px, py, px + scale, py, px + scale, py + scale); break;
                    case OPEN_SW: tri(shape, px, py, px + scale, py + scale, px, py + scale); break;
                    case OPEN_SE: tri(shape, px + scale, py, px + scale, py + scale, px, py + scale); break;
                    default: shape.append(new java.awt.Rectangle(px, py, scale, scale), false);
                }
                g.fill(shape);
            }
        }

        // Grid lines, then the Doom map's own lines on top for comparison.
        g.setColor(new Color(0, 0, 0, 40));
        for (int x = 0; x <= r.width; x++) g.drawLine(x * scale, 0, x * scale, img.getHeight());
        for (int y = 0; y <= r.height; y++) g.drawLine(0, y * scale, img.getWidth(), y * scale);

        double k = scale / (double) r.unitsPerTile;
        g.setStroke(new BasicStroke(Math.max(1f, scale / 8f)));
        for (DoomMap.Line l : map.lines) {
            boolean twoSided = l.back != DoomMap.NO_SIDE;
            g.setColor(l.special != 0 ? new Color(255, 200, 40) : twoSided ? new Color(255, 255, 255, 110) : Color.WHITE);
            double x1 = (map.vx[l.v1] - r.minX) * k + scale, y1 = (r.maxY - map.vy[l.v1]) * k + scale;
            double x2 = (map.vx[l.v2] - r.minX) * k + scale, y2 = (r.maxY - map.vy[l.v2]) * k + scale;
            g.draw(new Line2D.Double(x1, y1, x2, y2));
        }

        // Mechanisms: teleporter tiles cyan, destinations cyan dots, lifts green, exits orange.
        for (com.interrupt.dungeoneer.entities.Entity e : r.level.entities) {
            int px = (int) ((e.x - 0.5f) * scale), py = (int) ((e.y - 0.5f) * scale);
            if (e instanceof com.interrupt.dungeoneer.entities.areas.TeleportArea) {
                g.setColor(new Color(60, 230, 255));
                g.drawRect(px + 1, py + 1, scale - 3, scale - 3);
            } else if (e instanceof com.interrupt.dungeoneer.entities.WarpMarker) {
                g.setColor(new Color(60, 230, 255));
                g.fillOval(px + scale / 4, py + scale / 4, scale / 2, scale / 2);
            } else if (e instanceof com.interrupt.dungeoneer.entities.triggers.TriggeredElevator) {
                g.setColor(new Color(80, 255, 120));
                g.drawRect(px + 2, py + 2, scale - 5, scale - 5);
            } else if (e instanceof com.interrupt.dungeoneer.entities.triggers.TriggeredWarp
                    && ((com.interrupt.dungeoneer.entities.triggers.TriggeredWarp) e).useVerb.startsWith("EXIT")) {
                g.setColor(new Color(255, 140, 40));
                g.fillRect(px + scale / 4, py + scale / 4, scale / 2, scale / 2);
            }
        }
        // Things: monsters magenta, weapons white, ammo pale yellow, health green, armor blue, power-ups violet,
        // barrels brown, set pieces grey. Each dot sits at the thing's exact position, with a dark rim so it reads on any floor.
        int dot = Math.max(3, scale / 3);
        for (float[] t : r.things) {
            Things.Kind kind = Things.Kind.values()[(int) t[2]];
            int cx = (int) (t[0] * scale), cy = (int) (t[1] * scale);
            g.setColor(new Color(0, 0, 0, 160));
            g.fillOval(cx - dot / 2 - 1, cy - dot / 2 - 1, dot + 2, dot + 2);
            g.setColor(thingColor(kind));
            g.fillOval(cx - dot / 2, cy - dot / 2, dot, dot);
        }
        if (r.returnPortalX >= 0) {
            g.setColor(new Color(255, 215, 80));
            int d = Math.max(4, scale / 2);
            g.fillRect(r.returnPortalX * scale + scale / 2 - d / 2, r.returnPortalY * scale + scale / 2 - d / 2, d, d);
        }
        if (r.startTileX >= 0) {
            g.setColor(Color.RED);
            int d = Math.max(4, scale / 2);
            g.fillOval(r.startTileX * scale + scale / 2 - d / 2, r.startTileY * scale + scale / 2 - d / 2, d, d);
        }
        g.dispose();
        ImageIO.write(img, "png", out);
    }

    /**
     * Top-down PNG with Delver's own textures: each tile's floor, and along its edges a band of the wall
     * texture the game draws there (thick for walls, thin for steps up). Sky tiles are tinted blue.
     */
    public static void writeTextured(Converter.Result r, java.util.List<File> mods, File out) throws IOException {
        WallAtlases atlases = WallAtlases.load(mods);
        int scale = Math.max(8, Math.min(32, 2400 / Math.max(r.width, r.height)));
        BufferedImage img = new BufferedImage(r.width * scale, r.height * scale, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.setColor(new Color(16, 16, 18));
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        Tile[] tiles = r.level.tiles;
        int w = r.width;
        int[][] dirs = {{0, -1}, {0, 1}, {-1, 0}, {1, 0}};
        com.interrupt.helpers.TileEdges[] faces = {com.interrupt.helpers.TileEdges.South, com.interrupt.helpers.TileEdges.North,
                com.interrupt.helpers.TileEdges.West, com.interrupt.helpers.TileEdges.East};
        for (int y = 0; y < r.height; y++) {
            for (int x = 0; x < w; x++) {
                Tile t = tiles[x + y * w];
                if (t == null || t.renderSolid) continue;
                int px = x * scale, py = y * scale;
                java.awt.Shape clip = shape(t, px, py, scale);
                g.setClip(clip);
                draw(g, atlases.texture(t.floorTexAtlas, t.floorTex & 0xFF), px, py, scale, scale);
                if (Textures.SKY.atlas.equals(t.ceilTexAtlas) && t.ceilTex == Textures.SKY.index) {
                    g.setColor(new Color(90, 170, 255, 70));
                    g.fillRect(px, py, scale, scale);
                }
                if (t.tileSpaceType != Tile.TileSpaceType.EMPTY) {
                    // The slanted wall, drawn as a band along the diagonal's closed side.
                    g.setClip(null);
                    g.setStroke(new BasicStroke(Math.max(2f, scale / 5f)));
                    g.setPaint(texturePaint(atlases.texture(t.wallTexAtlas, t.wallTex & 0xFF), scale));
                    switch (t.tileSpaceType) {
                        case OPEN_NW: case OPEN_SE: g.draw(new Line2D.Float(px + scale, py, px, py + scale)); break;
                        default: g.draw(new Line2D.Float(px, py, px + scale, py + scale));
                    }
                }
                g.setClip(clip);
                for (int k = 0; k < 4; k++) {
                    int nx = x + dirs[k][0], ny = y + dirs[k][1];
                    if (nx < 0 || ny < 0 || nx >= w || ny >= r.height) continue;
                    Tile b = tiles[nx + ny * w];
                    // The neighbour's face that looks at this tile (see Surfaces.faceToward).
                    com.interrupt.helpers.TileEdges face = faces[k];
                    BufferedImage tex;
                    int band;
                    if (b == null || b.renderSolid) {
                        tex = b == null ? null : atlases.texture(b.getWallTexAtlas(face), b.getWallTex(face) & 0xFF);
                        band = Math.max(2, scale / 4);
                    } else if (b.floorHeight > t.floorHeight + 0.01f) {
                        tex = atlases.texture(b.getWallBottomTexAtlas(face), b.getWallBottomTex(face) & 0xFF);
                        band = Math.max(1, scale / 8);
                    } else continue;
                    int bx = px, by = py, bw = scale, bh = scale;
                    if (dirs[k][1] == -1) bh = band;
                    else if (dirs[k][1] == 1) { by = py + scale - band; bh = band; }
                    else if (dirs[k][0] == -1) bw = band;
                    else { bx = px + scale - band; bw = band; }
                    draw(g, tex, bx, by, bw, bh); // magenta: no texture
                }
                g.setClip(null);
            }
        }
        if (r.startTileX >= 0) {
            g.setColor(Color.RED);
            int d = Math.max(4, scale / 2);
            g.fillOval(r.startTileX * scale + scale / 2 - d / 2, r.startTileY * scale + scale / 2 - d / 2, d, d);
        }
        g.dispose();
        ImageIO.write(img, "png", out);
    }

    private static java.awt.Shape shape(Tile t, int px, int py, int scale) {
        Path2D.Float shape = new Path2D.Float();
        switch (t.tileSpaceType) {
            case OPEN_NW: tri(shape, px, py, px + scale, py, px, py + scale); break;
            case OPEN_NE: tri(shape, px, py, px + scale, py, px + scale, py + scale); break;
            case OPEN_SW: tri(shape, px, py, px + scale, py + scale, px, py + scale); break;
            case OPEN_SE: tri(shape, px + scale, py, px + scale, py + scale, px, py + scale); break;
            default: shape.append(new java.awt.Rectangle(px, py, scale, scale), false);
        }
        return shape;
    }

    private static void draw(Graphics2D g, BufferedImage tex, int x, int y, int w, int h) {
        if (tex == null) {
            g.setColor(new Color(255, 0, 255));
            g.fillRect(x, y, w, h);
        } else {
            g.drawImage(tex, x, y, w, h, null);
        }
    }

    private static java.awt.Paint texturePaint(BufferedImage tex, int scale) {
        if (tex == null) return new Color(255, 0, 255);
        return new java.awt.TexturePaint(tex, new java.awt.geom.Rectangle2D.Float(0, 0, scale, scale));
    }

    static Color thingColor(Things.Kind kind) {
        switch (kind) {
            case MONSTER: return new Color(255, 70, 220);
            case WEAPON: return Color.WHITE;
            case AMMO: return new Color(255, 240, 150);
            case HEALTH: return new Color(90, 255, 110);
            case ARMOR: return new Color(110, 170, 255);
            case POWERUP: return new Color(190, 120, 255);
            case DECORATION: return new Color(170, 170, 170);
            default: return new Color(150, 100, 60);
        }
    }

    private static void tri(Path2D.Float p, int x1, int y1, int x2, int y2, int x3, int y3) {
        p.moveTo(x1, y1);
        p.lineTo(x2, y2);
        p.lineTo(x3, y3);
        p.closePath();
    }

    private Preview() {}
}
