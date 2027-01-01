package com.everythingmoe.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/** Saved chats for the Ultron-style chat sheet: Main chat plus any chat the user adds. */
final class AiChats {

    static final class Chat {
        String title;
        final List<AiChat.Msg> messages = new ArrayList<AiChat.Msg>();
    }

    private static final Object LOCK = new Object();
    private static final int MAX_CHATS = 20;
    private static final int MAX_MESSAGES = 60;

    private AiChats() {
    }

    private static File file(Context context) {
        return new File(context.getApplicationContext().getFilesDir(), "ai_chats.json");
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("ai_assistant", Context.MODE_PRIVATE);
    }

    static List<Chat> all(Context context) {
        synchronized (LOCK) {
            return load(context);
        }
    }

    static int currentIndex(Context context) {
        List<Chat> list = all(context);
        int index = prefs(context).getInt("chat_current", 0);
        return index < 0 || index >= list.size() ? 0 : index;
    }

    static void setCurrent(Context context, int index) {
        prefs(context).edit().putInt("chat_current", Math.max(0, index)).apply();
    }

    static Chat current(Context context) {
        synchronized (LOCK) {
            List<Chat> list = load(context);
            int index = currentIndex(context);
            return list.get(index);
        }
    }

    static List<AiChat.Msg> currentMessages(Context context) {
        return current(context).messages;
    }

    static void addChat(Context context) {
        synchronized (LOCK) {
            List<Chat> list = load(context);
            if (list.size() >= MAX_CHATS) {
                return;
            }
            Chat chat = new Chat();
            chat.title = context.getString(R.string.ul_new_chat);
            list.add(chat);
            save(context, list);
            setCurrent(context, list.size() - 1);
        }
    }

    static void renameCurrent(Context context, String title) {
        synchronized (LOCK) {
            List<Chat> list = load(context);
            String clean = title == null ? "" : title.trim();
            if (clean.length() == 0) {
                return;
            }
            list.get(currentIndex(context)).title = clean.length() > 40 ? clean.substring(0, 40) : clean;
            save(context, list);
        }
    }

    static void deleteCurrent(Context context) {
        synchronized (LOCK) {
            List<Chat> list = load(context);
            if (list.size() <= 1) {
                list.get(0).messages.clear();
                save(context, list);
                return;
            }
            list.remove(currentIndex(context));
            save(context, list);
            setCurrent(context, 0);
        }
    }

    static void clearCurrent(Context context) {
        synchronized (LOCK) {
            List<Chat> list = load(context);
            list.get(currentIndex(context)).messages.clear();
            save(context, list);
        }
    }

    static void append(Context context, String role, String content) {
        append(context, role, content, "", "");
    }

    static void append(Context context, String role, String content, String image) {
        append(context, role, content, image, "");
    }

    static void append(Context context, String role, String content, String image, String audio) {
        synchronized (LOCK) {
            List<Chat> list = load(context);
            Chat chat = list.get(currentIndex(context));
            chat.messages.add(new AiChat.Msg(role, content, image, audio));
            while (chat.messages.size() > MAX_MESSAGES) {
                chat.messages.remove(0);
            }
            save(context, list);
        }
    }

    /** Replaces the words of the last message after on-phone speech to text. */
    static void replaceLast(Context context, String content) {
        synchronized (LOCK) {
            List<Chat> list = load(context);
            Chat chat = list.get(currentIndex(context));
            if (chat.messages.isEmpty()) {
                return;
            }
            int at = chat.messages.size() - 1;
            AiChat.Msg old = chat.messages.get(at);
            chat.messages.set(at, new AiChat.Msg(old.role, content, old.image, ""));
            save(context, list);
        }
    }

    /** Deletes one message of the current chat. */
    static void removeCurrentMessage(Context context, int index) {
        synchronized (LOCK) {
            List<Chat> list = load(context);
            Chat chat = list.get(currentIndex(context));
            if (index >= 0 && index < chat.messages.size()) {
                chat.messages.remove(index);
                save(context, list);
            }
        }
    }

    /** Sets or clears an emoji reaction on one message of the current chat. */
    static void reactCurrent(Context context, int index, String emoji) {
        synchronized (LOCK) {
            List<Chat> list = load(context);
            Chat chat = list.get(currentIndex(context));
            if (index >= 0 && index < chat.messages.size()) {
                chat.messages.get(index).react = emoji == null ? "" : emoji;
                save(context, list);
            }
        }
    }

    // ------------------------------------------------------------- activity tab

    private static File activityFile(Context context) {
        return new File(context.getApplicationContext().getFilesDir(), "ai_activity.json");
    }

    static void logActivity(Context context, String line) {
        synchronized (LOCK) {
            List<String> list = activity(context);
            list.add(0, line);
            while (list.size() > 30) {
                list.remove(list.size() - 1);
            }
            try {
                JSONArray array = new JSONArray();
                for (String item : list) {
                    array.put(item);
                }
                FileOutputStream out = new FileOutputStream(activityFile(context));
                try {
                    out.write(array.toString().getBytes("UTF-8"));
                } finally {
                    out.close();
                }
            } catch (Exception e) {
                // The activity list is a convenience; a failed save never blocks a command.
            }
        }
    }

    static List<String> activity(Context context) {
        List<String> list = new ArrayList<String>();
        File file = activityFile(context);
        if (!file.exists()) {
            return list;
        }
        try {
            String text = readFile(file, 128 * 1024);
            JSONArray array = new JSONArray(text);
            for (int i = 0; i < array.length(); i++) {
                list.add(array.optString(i, ""));
            }
        } catch (Exception e) {
            return list;
        }
        return list;
    }

    // ------------------------------------------------------------- storage

    private static List<Chat> load(Context context) {
        List<Chat> list = new ArrayList<Chat>();
        File file = file(context);
        if (file.exists()) {
            try {
                JSONArray array = new JSONArray(readFile(file, 1024 * 1024));
                for (int i = 0; i < array.length(); i++) {
                    JSONObject item = array.optJSONObject(i);
                    if (item == null) {
                        continue;
                    }
                    Chat chat = new Chat();
                    chat.title = item.optString("title", "Main chat");
                    JSONArray messages = item.optJSONArray("messages");
                    if (messages != null) {
                        for (int m = 0; m < messages.length(); m++) {
                            JSONObject msg = messages.optJSONObject(m);
                            if (msg != null) {
                                AiChat.Msg row = new AiChat.Msg(
                                        msg.optString("role", "user"), msg.optString("content", ""),
                                        msg.optString("image", ""), msg.optString("audio", ""));
                                row.react = msg.optString("react", "");
                                chat.messages.add(row);
                            }
                        }
                    }
                    list.add(chat);
                }
            } catch (Exception e) {
                list.clear();
            }
        }
        if (list.isEmpty()) {
            Chat chat = new Chat();
            chat.title = context.getString(R.string.ul_main_chat);
            list.add(chat);
        }
        return list;
    }

    private static void save(Context context, List<Chat> list) {
        try {
            JSONArray array = new JSONArray();
            for (int i = 0; i < list.size(); i++) {
                Chat chat = list.get(i);
                JSONArray messages = new JSONArray();
                for (AiChat.Msg msg : chat.messages) {
                    JSONObject item = new JSONObject().put("role", msg.role).put("content", msg.content);
                    if (msg.hasImage()) {
                        item.put("image", msg.image);
                    }
                    if (msg.hasAudio()) {
                        item.put("audio", msg.audio);
                    }
                    if (msg.react != null && msg.react.length() > 0) {
                        item.put("react", msg.react);
                    }
                    messages.put(item);
                }
                array.put(new JSONObject().put("title", chat.title).put("messages", messages));
            }
            FileOutputStream out = new FileOutputStream(file(context));
            try {
                out.write(array.toString().getBytes("UTF-8"));
            } finally {
                out.close();
            }
        } catch (Exception e) {
            // History is a convenience; a failed save never blocks an answer.
        }
    }

    private static String readFile(File file, int limit) throws Exception {
        FileInputStream in = new FileInputStream(file);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int got;
            while ((got = in.read(buf)) >= 0) {
                out.write(buf, 0, got);
                if (out.size() > limit) {
                    break;
                }
            }
            return out.toString("UTF-8");
        } finally {
            in.close();
        }
    }
}
