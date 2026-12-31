package app.tidecast.tv;

import java.io.*;
import java.util.*;

/** Keeps the last channel, movie and series lists on the device, so the next start is instant. Holds no logins. */
final class ListCache {
    static File dir; // set at start
    private static final int VERSION = 1;

    private static File file(Profile p, String kind) { return new File(dir, "list-" + p.id + "-" + kind); }

    static List<Item> read(Profile p, String kind) {
        if (dir == null) return null;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file(p, kind)), 65536))) {
            if (in.readInt() != VERSION) return null;
            String[] groups = new String[in.readInt()];
            for (int i = 0; i < groups.length; i++) groups[i] = in.readUTF();
            int n = in.readInt();
            List<Item> out = new ArrayList<>(n);
            for (int k = 0; k < n; k++) {
                Item i = new Item();
                i.kind = kind;
                i.id = in.readUTF(); i.name = in.readUTF(); i.logo = in.readUTF(); i.ext = in.readUTF();
                i.group = groups[in.readInt()];
                out.add(i);
            }
            return out;
        } catch (IOException | RuntimeException e) { return null; } // missing or damaged: download instead
    }

    static synchronized void write(Profile p, String kind, List<Item> list) {
        if (dir == null || list.isEmpty()) return;
        File to = file(p, kind), part = new File(to.getPath() + ".part");
        try {
            Map<String, Integer> groups = new LinkedHashMap<>();
            for (Item i : list) if (!groups.containsKey(i.group)) groups.put(i.group, groups.size());
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(part), 65536))) {
                out.writeInt(VERSION);
                out.writeInt(groups.size());
                for (String g : groups.keySet()) out.writeUTF(clip(g));
                out.writeInt(list.size());
                for (Item i : list) {
                    out.writeUTF(clip(i.id)); out.writeUTF(clip(i.name));
                    out.writeUTF(i.logo.length() > 4000 ? "" : i.logo); out.writeUTF(clip(i.ext));
                    out.writeInt(groups.get(i.group));
                }
            }
            if (!part.renameTo(to)) part.delete();
        } catch (IOException | RuntimeException e) { part.delete(); }
    }
    private static String clip(String s) { return s.length() > 4000 ? s.substring(0, 4000) : s; }

    static void forget(Profile p) {
        for (String k : new String[]{Item.LIVE, Item.MOVIES, Item.SERIES}) file(p, k).delete();
    }
}
