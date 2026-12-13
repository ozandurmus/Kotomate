package com.kotomate.app.map;

import com.kotomate.core.nav.Coord;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A named place on a zone map (NPC, monster spawn, boss), loaded from {@code <zone>-points.csv} with the columns
 * {@code type,name,info,x,y,incomplete_extra}. {@code incompleteExtra} counts further spawn points the source listed
 * only as "+N" (unknown positions).
 */
public record MapPoint(Type type, String name, String info, Coord at, int incompleteExtra) {

    public enum Type { NPC, MOB, BOSS, OTHER }

    public static Type typeOf(String s) {
        if (s == null) return Type.OTHER;
        return switch (s.trim().toUpperCase(Locale.ROOT)) {
            case "NPC" -> Type.NPC;
            case "MOB" -> Type.MOB;
            case "BOSS" -> Type.BOSS;
            default -> Type.OTHER;
        };
    }

    /** Reads the CSV; lines that do not parse are skipped (counted in {@code skipped}, may be null). */
    public static List<MapPoint> load(Path csv, int[] skipped) throws IOException {
        return parse(Files.readAllLines(csv, StandardCharsets.UTF_8), skipped);
    }

    /** Parses CSV lines (header optional); lines that do not parse are counted in {@code skipped}. */
    public static List<MapPoint> parse(List<String> lines, int[] skipped) {
        List<MapPoint> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (i == 0 && line.toLowerCase(Locale.ROOT).startsWith("type,")) continue;
            if (line.isBlank()) continue;
            List<String> f = splitCsv(line);
            try {
                int extra = f.size() > 5 && !f.get(5).isBlank() ? Integer.parseInt(f.get(5).trim()) : 0;
                out.add(new MapPoint(typeOf(f.get(0)), f.get(1), f.get(2),
                        new Coord(Integer.parseInt(f.get(3).trim()), Integer.parseInt(f.get(4).trim())), extra));
            } catch (RuntimeException e) {
                if (skipped != null && skipped.length > 0) skipped[0]++;
            }
        }
        return out;
    }

    /** One CSV line for a new place (fields quoted when needed). */
    public static String csvRow(Type type, String name, String info, Coord at) {
        return type.name() + "," + quote(name) + "," + quote(info) + "," + at.x() + "," + at.y() + ",";
    }

    static String quote(String s) {
        String v = s == null ? "" : s.replace('\r', ' ').replace('\n', ' ').trim();
        if (v.indexOf(',') < 0 && v.indexOf('"') < 0) return v;
        return '"' + v.replace("\"", "\"\"") + '"';
    }

    /** Splits one CSV line (double quotes, "" inside quotes). */
    static List<String> splitCsv(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cur.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    cur.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(cur.toString());
        return out;
    }
}
