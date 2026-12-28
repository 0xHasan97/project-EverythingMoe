package com.everythingmoe.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Carries the offline call profile, blocked list, chat history, waiting files and
 * attachments into the app's encrypted Backup & sync file. Chat lines are opened
 * from the AndroidKeyStore key while sealing the backup, and sealed again with the
 * key on the phone that restores them, so a backup also opens after a reinstall.
 */
final class CallBackup {

    private static final int MAX_FILE = 4 * 1024 * 1024;
    private static final int MAX_TOTAL = 16 * 1024 * 1024;

    private CallBackup() {
    }

    private static SecretKey key(Context context, boolean create) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (!keyStore.containsAlias(CallSession.CHAT_KEY_ALIAS)) {
            if (!create) {
                return null;
            }
            KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(CallSession.CHAT_KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build());
            generator.generateKey();
        }
        return (SecretKey) keyStore.getKey(CallSession.CHAT_KEY_ALIAS, null);
    }

    static String sealText(Context context, String text) throws Exception {
        SecretKey secret = key(context, true);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, secret);
        return Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + ":"
                + Base64.encodeToString(cipher.doFinal(CallSession.utf(text)), Base64.NO_WRAP);
    }

    static String unsealText(Context context, String text) throws Exception {
        String[] split = text == null ? new String[0] : text.split(":", 2);
        if (split.length != 2) {
            throw new IOException("bad line");
        }
        SecretKey secret = key(context, false);
        if (secret == null) {
            throw new IOException("no key");
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, secret,
                new GCMParameterSpec(128, Base64.decode(split[0], Base64.NO_WRAP)));
        return CallSession.str(cipher.doFinal(Base64.decode(split[1], Base64.NO_WRAP)));
    }

    /** True when this phone has any offline chat data that a Drive restore must not replace. */
    static boolean hasData(Context context) {
        File dir = new File(context.getFilesDir(), "call");
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                String name = file.getName();
                if (file.isFile() && (name.startsWith("chat_") || name.startsWith("hp_"))) {
                    return true;
                }
            }
        }
        for (String sub : new String[]{"sent", "recv", "pending", "voice"}) {
            File[] inside = new File(dir, sub).listFiles();
            if (inside != null && inside.length > 0) {
                return true;
            }
        }
        SharedPreferences prefs = context.getSharedPreferences("call_prefs", Context.MODE_PRIVATE);
        for (String name : prefs.getAll().keySet()) {
            if (name.startsWith("hn_")) {
                return true;
            }
        }
        return false;
    }

    static JSONObject snapshot(Context context) throws Exception {
        File dir = new File(context.getFilesDir(), "call");
        JSONObject out = new JSONObject();

        SharedPreferences prefs = context.getSharedPreferences("call_prefs", Context.MODE_PRIVATE);
        JSONObject prefsOut = new JSONObject();
        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            if (entry.getKey().startsWith("pk_") && entry.getValue() instanceof String) {
                String sealed = (String) entry.getValue();
                if (sealed.length() > 0) {
                    try {
                        JSONObject encoded = Backup.encode(unsealText(context, sealed));
                        if (encoded != null) {
                            prefsOut.put(entry.getKey(), encoded);
                        }
                    } catch (Exception e) {
                        // A pairing key that cannot be opened stays out of the backup.
                    }
                }
                continue;
            }
            JSONObject encoded = Backup.encode(entry.getValue());
            if (encoded != null) {
                prefsOut.put(entry.getKey(), encoded);
            }
        }
        out.put("prefs", prefsOut);

        JSONObject chats = new JSONObject();
        Set<String> wanted = new LinkedHashSet<String>();
        File[] logs = dir.listFiles();
        if (logs != null) {
            Arrays.sort(logs, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return a.getName().compareTo(b.getName());
                }
            });
            for (File file : logs) {
                String fileName = file.getName();
                if (!file.isFile() || !fileName.startsWith("chat_")) {
                    continue;
                }
                String id = CallUtil.safeId(fileName.substring(5));
                if (id.length() == 0) {
                    continue;
                }
                JSONArray list = new JSONArray();
                BufferedReader reader = new BufferedReader(new FileReader(file));
                String line;
                while ((line = reader.readLine()) != null) {
                    try {
                        String[] parts = unsealText(context, line).split("\t", 4);
                        if (parts.length != 4) {
                            continue;
                        }
                        long time = Long.parseLong(parts[0]);
                        boolean outgoing = "1".equals(parts[1]);
                        byte kind = Byte.parseByte(parts[2]);
                        byte[] body = Base64.decode(parts[3], Base64.NO_WRAP);
                        JSONObject item = new JSONObject();
                        item.put("time", time);
                        item.put("out", outgoing);
                        item.put("kind", (int) kind);
                        if (kind == CallSession.EVENT || kind == CallSession.TEXT) {
                            item.put("text", CallSession.str(body));
                        } else {
                            String[] split = CallSession.str(body).split("\n", 2);
                            String path = split[0];
                            String name = split.length > 1 ? split[1] : new File(path).getName();
                            String rel = relative(dir, new File(path));
                            item.put("name", name);
                            if (rel.length() > 0) {
                                item.put("rel", rel);
                                wanted.add(rel);
                            }
                        }
                        list.put(item);
                    } catch (Exception e) {
                        // One damaged history line is left out of the backup.
                    }
                }
                reader.close();
                chats.put(id, list);
            }
        }
        out.put("chats", chats);

        if (logs != null) {
            for (File file : logs) {
                String name = file.getName();
                if (file.isFile() && name.startsWith("hp_")) {
                    wanted.add(safeRelative(name));
                }
            }
        }
        File[] pending = new File(dir, "pending").listFiles();
        if (pending != null) {
            Arrays.sort(pending, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return a.getName().compareTo(b.getName());
                }
            });
            for (File file : pending) {
                if (file.isFile()) {
                    String rel = safeRelative("pending/" + file.getName());
                    if (rel.length() > 0) {
                        wanted.add(rel);
                    }
                }
            }
        }

        JSONObject files = new JSONObject();
        long total = 0;
        for (String rawRel : wanted) {
            String rel = safeRelative(rawRel);
            if (rel.length() == 0) {
                continue;
            }
            File file = new File(dir, rel);
            if (!file.isFile() || file.length() <= 0 || file.length() > MAX_FILE
                    || total + file.length() > MAX_TOTAL) {
                continue;
            }
            byte[] bytes = readFile(file);
            if (bytes == null) {
                continue;
            }
            files.put(rel, Base64.encodeToString(bytes, Base64.NO_WRAP));
            total += bytes.length;
        }
        out.put("files", files);
        return out;
    }

    static void restore(Context context, JSONObject data) throws Exception {
        if (data == null) {
            return;
        }
        File dir = new File(context.getFilesDir(), "call");
        dir.mkdirs();
        for (String sub : new String[]{"sent", "recv", "pending", "voice"}) {
            File folder = new File(dir, sub);
            folder.mkdirs();
            File[] old = folder.listFiles();
            if (old != null) {
                for (File file : old) {
                    deleteTree(file);
                }
            }
        }
        File[] top = dir.listFiles();
        if (top != null) {
            for (File file : top) {
                String name = file.getName();
                if (file.isFile() && (name.startsWith("chat_") || name.startsWith("hp_"))) {
                    file.delete();
                }
            }
        }

        JSONObject files = data.optJSONObject("files");
        if (files != null) {
            Iterator<String> keys = files.keys();
            while (keys.hasNext()) {
                String raw = keys.next();
                String rel = safeRelative(raw);
                if (rel.length() == 0) {
                    continue;
                }
                byte[] bytes;
                try {
                    bytes = Base64.decode(files.optString(raw, ""), Base64.NO_WRAP);
                } catch (IllegalArgumentException e) {
                    continue;
                }
                if (bytes.length == 0 || bytes.length > MAX_FILE) {
                    continue;
                }
                File target = new File(dir, rel);
                File parent = target.getParentFile();
                if (parent != null) {
                    parent.mkdirs();
                }
                FileOutputStream output = new FileOutputStream(target);
                output.write(bytes);
                output.close();
            }
        }

        SharedPreferences prefs = context.getSharedPreferences("call_prefs", Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit().clear();
        JSONObject prefsIn = data.optJSONObject("prefs");
        if (prefsIn != null) {
            Iterator<String> keys = prefsIn.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                JSONObject encoded = prefsIn.optJSONObject(key);
                if (encoded == null) {
                    continue;
                }
                if (key.startsWith("pk_") && "s".equals(encoded.optString("t"))) {
                    String plain = encoded.optString("v");
                    if (plain.length() > 0) {
                        try {
                            editor.putString(key, sealText(context, plain));
                        } catch (Exception e) {
                            // Skip a pairing key that cannot be sealed on this phone.
                        }
                    }
                } else {
                    Backup.putEncoded(editor, key, encoded);
                }
            }
        }
        if (!editor.commit()) {
            throw new IOException("The chat settings could not be written");
        }

        JSONObject chats = data.optJSONObject("chats");
        if (chats != null) {
            Iterator<String> ids = chats.keys();
            while (ids.hasNext()) {
                String rawId = ids.next();
                String id = CallUtil.safeId(rawId);
                JSONArray list = chats.optJSONArray(rawId);
                if (id.length() == 0 || !id.equals(rawId) || list == null) {
                    continue;
                }
                StringBuilder log = new StringBuilder();
                for (int i = 0; i < list.length(); i++) {
                    JSONObject item = list.optJSONObject(i);
                    if (item == null) {
                        continue;
                    }
                    long time = item.optLong("time", System.currentTimeMillis());
                    boolean outgoing = item.optBoolean("out", false);
                    byte kind = (byte) item.optInt("kind", CallSession.TEXT);
                    String content;
                    if (kind == CallSession.EVENT || kind == CallSession.TEXT) {
                        content = Base64.encodeToString(
                                CallSession.utf(item.optString("text", "")), Base64.NO_WRAP);
                    } else {
                        String name = CallUtil.safeName(item.optString("name", ""), "file");
                        String rel = safeRelative(item.optString("rel", ""));
                        String path = rel.length() > 0
                                ? new File(dir, rel).getAbsolutePath() : "";
                        content = Base64.encodeToString(
                                CallSession.utf(path + "\n" + name), Base64.NO_WRAP);
                    }
                    log.append(sealText(context, time + "\t" + (outgoing ? "1" : "0")
                            + "\t" + ((int) kind & 0xFF) + "\t" + content)).append('\n');
                }
                File target = new File(dir, "chat_" + id);
                FileOutputStream output = new FileOutputStream(target);
                output.write(CallSession.utf(log.toString()));
                output.close();
            }
        }
    }

    /** A relative path inside the call folder that cannot escape it. */
    static String safeRelative(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.replace('\\', '/');
        if (value.length() == 0 || value.startsWith("/") || value.indexOf(':') >= 0
                || value.contains("..")) {
            return "";
        }
        String[] parts = value.split("/");
        if (parts.length == 1) {
            String name = parts[0];
            if (name.startsWith("hp_") && name.length() > 3
                    && CallUtil.safeName(name, "").equals(name)) {
                return name;
            }
            return "";
        }
        if (parts.length != 2) {
            return "";
        }
        String folder = parts[0];
        String name = parts[1];
        if (!"sent".equals(folder) && !"recv".equals(folder)
                && !"voice".equals(folder) && !"pending".equals(folder)) {
            return "";
        }
        if (name.length() == 0 || !CallUtil.safeName(name, "").equals(name)) {
            return "";
        }
        return folder + "/" + name;
    }

    private static String relative(File dir, File file) {
        try {
            String base = dir.getCanonicalPath();
            String path = file.getCanonicalPath();
            if (!path.startsWith(base + File.separator)) {
                return "";
            }
            return safeRelative(path.substring(base.length() + 1).replace(File.separatorChar, '/'));
        } catch (IOException e) {
            return "";
        }
    }

    private static void deleteTree(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteTree(child);
                }
            }
        }
        file.delete();
    }

    private static byte[] readFile(File file) {
        try {
            FileInputStream input = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) > 0) {
                out.write(buffer, 0, count);
            }
            input.close();
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }
}
