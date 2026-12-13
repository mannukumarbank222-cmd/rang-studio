package com.playrang.rangstudio;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v5.1 video maker — the pure-Java half of story mode (unit tested): the scene planner prompt (English image prompts +
 * a fixed character sheet + a style), parsing it, the per-scene image prompt that repeats the character sheet for
 * consistency, seeds, speaker lines and their subtitles, voice pitch per character, the order in which scenes get the
 * (slow, rate-limited) AI pictures, Retry-After parsing and an offline story so every video has characters.
 */
final class StoryPlan {
    private StoryPlan() {}

    static final int ENV_HZ = 50;            // lip-sync loudness samples per second
    static final double LINE_GAP = 0.22;     // silence between two speakers' lines (s)

    static final String SRC_POLLI = "AI · Pollinations", SRC_GEMINI = "AI · Gemini", SRC_WIKI = "फ़ोटो · Wikimedia Commons",
            SRC_OPENVERSE = "फ़ोटो · Openverse", SRC_CARTOON = "कार्टून · फ़ोन पर बना", SRC_CACHE = " (कैश)";

    static final String STYLE_STORY = "Indian cartoon illustration, Pixar-like 3D animation style, vibrant colours, soft cinematic lighting";
    static final String STYLE_FACTS = "realistic photograph, natural light, high detail, documentary style";

    static final class Character {
        String id = "", name = "", enName = "", gender = "male", type = "adult", look = "", clothes = "", colorHint = "";
        int age = 30;
        Character() { }
        Character(String id, String name, String enName, String gender, int age, String look, String clothes) {
            this.id = id; this.name = name; this.enName = enName; this.gender = gender; this.age = age; this.look = look; this.clothes = clothes;
            this.type = typeFor(age);
        }
        boolean female() { return gender.startsWith("f") || gender.startsWith("w") || gender.startsWith("g"); }
        /** Stable seed so the same character keeps the same face across scenes. */
        int seed() { return Math.abs((enName.toLowerCase(Locale.ROOT) + "|" + clothes.toLowerCase(Locale.ROOT)).hashCode() % 900000) + 1000; }
        /** "Raju: 10-year-old Indian boy, thin, short black hair, wearing yellow kurta and blue shorts" */
        String sheet() {
            StringBuilder sb = new StringBuilder();
            sb.append(enName.isEmpty() ? id : enName).append(": ");
            sb.append(age).append("-year-old Indian ").append(noun());
            if (!look.isEmpty()) sb.append(", ").append(look);
            if (!clothes.isEmpty()) sb.append(", wearing ").append(clothes);
            return sb.toString();
        }
        String noun() {
            boolean f = female();
            if ("child".equals(type)) return f ? "girl" : "boy";
            if ("old".equals(type)) return f ? "grandmother" : "grandfather";
            return f ? "woman" : "man";
        }
    }

    static String typeFor(int age) { return age < 15 ? "child" : age >= 58 ? "old" : "adult"; }

    static final class Line {
        String who = "narrator", text = "";
        double start, dur;   // within the scene's narration (s)
        Line() { }
        Line(String who, String text) { this.who = who == null || who.trim().isEmpty() ? "narrator" : who.trim(); this.text = text == null ? "" : text.trim(); }
    }

    static final class Story {
        String title = "", kind = "story", style = STYLE_STORY;
        boolean noCast;   // v6.1: bhajan / shayari / wishes / slideshow: no presenter drawn over the pictures
        List<Character> chars = new ArrayList<>();
        List<VideoPlan.Scene> scenes = new ArrayList<>();
        boolean story() { return !"facts".equals(kind); }
        Character find(String who) {
            if (who == null) return null;
            String w = who.trim().toLowerCase(Locale.ROOT);
            for (Character c : chars) if (c.id.equalsIgnoreCase(w) || c.name.equalsIgnoreCase(who.trim()) || c.enName.equalsIgnoreCase(w)) return c;
            return null;
        }
    }

    // ------------------------------------------------------------------ is it a story?
    private static final String[] STORY_W = {"कहानी", "कथा", "किस्सा", "क़िस्सा", "रहस्य", "kahani", "kahaani", "story", "tale", "भूत", "bhoot",
            "राजा", "रानी", "परी", "जादू", "jadu", "दादी", "नानी", "हवेली", "haveli", "moral", "सीख", "बच्चों", "cartoon", "कार्टून", "dialogue", "संवाद"};

    static boolean looksLikeStory(String topic) {
        String t = topic == null ? "" : topic.toLowerCase(Locale.ROOT);
        for (String w : STORY_W) if (t.contains(w)) return true;
        return false;
    }

    // ------------------------------------------------------------------ planner prompt
    static final String SYSTEM =
            "You plan short Hindi videos that a phone renders automatically: narration + one picture per scene. "
            + "All spoken text is simple, natural Hindi in Devanagari (common English words may stay English). "
            + "All image prompts, looks, clothes and settings are in ENGLISH only. No markdown. Reply with ONE JSON object only.";

    static String prompt(String topic, VideoPlan.Spec s, boolean storyHint, int from, int count, Story sofar, String summary) {
        StringBuilder p = new StringBuilder();
        p.append("Idea from the user: ").append(topic).append('\n');
        p.append(s.vertical ? "Format: SHORT vertical video (9:16), about " : "Format: LONG horizontal video (16:9), about ")
                .append(s.targetSec).append(" seconds, ").append(s.scenes).append(" scenes in total.\n");
        p.append(storyHint ? "This is a STORY: kind=\"story\". Use 2-3 named characters who talk to each other, plus a narrator.\n"
                : "Decide kind: \"story\" for a story/tale/drama (characters talk), otherwise \"facts\" (a narrator explains).\n");
        if (from > 0 && sofar != null) {
            p.append("Title: ").append(sofar.title).append(". kind: ").append(sofar.kind).append(". style: ").append(sofar.style).append('\n');
            p.append("Characters (keep EXACTLY these, same ids and looks): ").append(charsJson(sofar.chars)).append('\n');
            p.append("Scenes 1-").append(from).append(" are written; so far: ").append(summary).append('\n');
            p.append("Write the NEXT ").append(count).append(" scenes (continue, do not repeat")
                    .append(from + count >= s.scenes ? ", end with a short closing line" : "").append("). Do not repeat \"characters\".\n");
        } else {
            p.append("Write ").append(count >= s.scenes ? "all " + count + " scenes: start with a hook, end with a short closing line.\n"
                    : "the first " + count + " scenes.\n");
        }
        int words = s.wordsPerScene;
        p.append("Each scene has \"lines\": who speaks and what (\"who\" = \"narrator\" or a character id), about ").append(words)
                .append(" Hindi words in total per scene; in a story most scenes have 1-3 short character lines.\n");
        p.append("Each scene also has: \"setting\" (one of: haveli, house, room, village, forest, city, river, school, temple, park, road, palace, market),")
                .append(" \"time\" (day or night), \"chars\" (ids in the scene), \"action\" (talk, walk, scared, happy, sad, surprised, think),")
                .append(" \"image\" (ENGLISH, one concrete picture: who does what where, camera angle; no names of real people; no text in the image),")
                .append(" \"search\" (2-3 ENGLISH keywords for a stock photo).\n");
        p.append("\"characters\": each {\"id\" (lowercase latin), \"name\" (Hindi), \"en\" (latin name), \"gender\" (male/female), \"age\" (number),")
                .append(" \"look\" (ENGLISH: build, face, hair), \"clothes\" (ENGLISH: exact garments + colours, e.g. yellow kurta and blue jeans)}.")
                .append(" For facts use one presenter character.\n");
        p.append("\"style\": ENGLISH art style for every picture — stories: \"").append(STYLE_STORY).append("\"; facts: \"").append(STYLE_FACTS).append("\".\n");
        p.append("JSON: {\"title\":\"short Hindi title\",\"kind\":\"story\",\"style\":\"...\",\"characters\":[...],\"scenes\":[{\"setting\":\"haveli\",\"time\":\"night\",")
                .append("\"chars\":[\"raju\"],\"action\":\"walk\",\"image\":\"...\",\"search\":\"...\",\"lines\":[{\"who\":\"narrator\",\"text\":\"...\"},{\"who\":\"raju\",\"text\":\"...\"}]}]}");
        return p.toString();
    }

    private static String charsJson(List<Character> cs) {
        JSONArray a = new JSONArray();
        for (Character c : cs) {
            try {
                a.put(new JSONObject().put("id", c.id).put("name", c.name).put("en", c.enName).put("gender", c.gender).put("age", c.age)
                        .put("look", c.look).put("clothes", c.clothes));
            } catch (Exception ignored) { }
        }
        return a.toString();
    }

    // ------------------------------------------------------------------ parsing
    /** Parses one planner reply into story (title/kind/style/characters only when not set yet) and appends its scenes. @return scenes added */
    static int parseInto(String reply, Story st) {
        JSONObject o = obj(reply);
        JSONArray arr = o == null ? null : o.optJSONArray("scenes");
        if (o != null) {
            if (st.title.isEmpty()) st.title = o.optString("title", "").trim();
            String k = o.optString("kind", "").trim().toLowerCase(Locale.ROOT);
            if (st.scenes.isEmpty() && (k.equals("facts") || k.equals("story"))) st.kind = k;
            String style = englishOnly(o.optString("style", ""));
            if (st.scenes.isEmpty() && style.length() > 8) st.style = style;
            else if (st.scenes.isEmpty()) st.style = st.story() ? STYLE_STORY : STYLE_FACTS;
            JSONArray cs = o.optJSONArray("characters");
            if (cs != null && st.chars.isEmpty()) {
                for (int i = 0; i < cs.length() && st.chars.size() < 4; i++) {
                    JSONObject c = cs.optJSONObject(i);
                    if (c == null) continue;
                    Character ch = new Character();
                    ch.enName = englishOnly(first(c, "en", "en_name", "english_name", "latin"));
                    ch.name = first(c, "name", "hindi_name").trim();
                    ch.id = first(c, "id").trim().toLowerCase(Locale.ROOT);
                    if (ch.id.isEmpty()) ch.id = ch.enName.isEmpty() ? "c" + (i + 1) : ch.enName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
                    if (ch.enName.isEmpty()) ch.enName = cap(ch.id);
                    if (ch.name.isEmpty()) ch.name = ch.enName;
                    ch.gender = first(c, "gender", "sex").trim().toLowerCase(Locale.ROOT);
                    if (ch.gender.isEmpty()) ch.gender = "male";
                    ch.age = c.optInt("age", ageWord(first(c, "age")));
                    ch.type = typeFor(ch.age);
                    ch.look = englishOnly(first(c, "look", "appearance", "face"));
                    ch.clothes = englishOnly(first(c, "clothes", "outfit", "dress", "clothing"));
                    st.chars.add(ch);
                }
            }
        }
        if (arr == null) {
            // older/simpler shapes: a bare array, or {"scenes":[{"text","visual"}]}
            List<VideoPlan.Scene> old = VideoPlan.parseScenes(reply);
            for (VideoPlan.Scene s : old) {
                s.lines.add(new Line("narrator", s.text));
                s.prompt = englishOnly(s.visual);
                st.scenes.add(s);
            }
            return old.size();
        }
        int added = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject sc = arr.optJSONObject(i);
            if (sc == null) continue;
            VideoPlan.Scene s = new VideoPlan.Scene();
            JSONArray ls = sc.optJSONArray("lines");
            if (ls == null) ls = sc.optJSONArray("dialogue");
            if (ls != null) {
                for (int k = 0; k < ls.length(); k++) {
                    JSONObject l = ls.optJSONObject(k);
                    if (l == null) { String t = ls.optString(k, ""); if (!t.trim().isEmpty()) s.lines.add(new Line("narrator", VideoPlan.clean(t))); continue; }
                    String text = VideoPlan.clean(first(l, "text", "line", "hindi", "say"));
                    if (text.isEmpty()) continue;
                    String who = first(l, "who", "speaker", "character", "name");
                    Character c = st.find(who);
                    s.lines.add(new Line(c != null ? c.id : (who.trim().isEmpty() || isNarrator(who) ? "narrator" : who.trim().toLowerCase(Locale.ROOT)), text));
                }
            }
            if (s.lines.isEmpty()) {
                String text = VideoPlan.clean(first(sc, "text", "narration", "voiceover"));
                if (!text.isEmpty()) s.lines.add(new Line("narrator", text));
            }
            if (s.lines.isEmpty()) continue;
            // unknown speaker ids become the narrator (the voice still reads them)
            for (Line l : s.lines) if (!"narrator".equals(l.who) && st.find(l.who) == null) l.who = "narrator";
            StringBuilder all = new StringBuilder();
            for (Line l : s.lines) { if (all.length() > 0) all.append(' '); all.append(l.text); }
            s.text = all.toString();
            s.setting = first(sc, "setting", "place", "location").trim().toLowerCase(Locale.ROOT);
            s.time = first(sc, "time").trim().toLowerCase(Locale.ROOT);
            s.action = first(sc, "action", "mood").trim().toLowerCase(Locale.ROOT);
            s.prompt = englishOnly(first(sc, "image", "image_prompt", "prompt", "visual"));
            s.visual = s.prompt;
            s.search = englishOnly(first(sc, "search", "keywords", "query"));
            JSONArray ch = sc.optJSONArray("chars");
            if (ch == null) ch = sc.optJSONArray("characters");
            if (ch != null) for (int k = 0; k < ch.length(); k++) { Character c = st.find(ch.optString(k, "")); if (c != null && !s.chars.contains(c.id)) s.chars.add(c.id); }
            for (Line l : s.lines) if (!"narrator".equals(l.who) && !s.chars.contains(l.who)) s.chars.add(l.who);
            st.scenes.add(s);
            added++;
        }
        return added;
    }

    /** For a user's own script: characters/style from the AI and one {setting,time,chars,image,search} per scene, in order. */
    static void applyVisuals(String reply, Story st) {
        JSONObject o = obj(reply);
        if (o == null) return;
        String k = o.optString("kind", "").trim().toLowerCase(Locale.ROOT);
        if (k.equals("facts") || k.equals("story")) st.kind = k;
        String style = englishOnly(o.optString("style", ""));
        st.style = style.length() > 8 ? style : st.story() ? STYLE_STORY : STYLE_FACTS;
        // reuse the character parser with an empty scene list
        JSONObject only = new JSONObject();
        try { only.put("characters", o.optJSONArray("characters") == null ? new JSONArray() : o.optJSONArray("characters")); only.put("scenes", new JSONArray()); } catch (Exception ignored) { }
        Story tmp = new Story();
        parseInto(only.toString(), tmp);
        if (st.chars.isEmpty()) st.chars.addAll(tmp.chars);
        JSONArray vs = o.optJSONArray("visuals");
        if (vs == null) vs = o.optJSONArray("scenes");
        for (int i = 0; vs != null && i < vs.length() && i < st.scenes.size(); i++) {
            VideoPlan.Scene s = st.scenes.get(i);
            JSONObject v = vs.optJSONObject(i);
            if (v == null) { s.prompt = englishOnly(vs.optString(i, "")); continue; }
            s.setting = first(v, "setting", "place").trim().toLowerCase(Locale.ROOT);
            s.time = first(v, "time").trim().toLowerCase(Locale.ROOT);
            s.prompt = englishOnly(first(v, "image", "prompt", "visual"));
            s.visual = s.prompt;
            s.search = englishOnly(first(v, "search", "keywords"));
            JSONArray ch = v.optJSONArray("chars");
            if (ch != null) for (int j = 0; j < ch.length(); j++) { Character c = st.find(ch.optString(j, "")); if (c != null && !s.chars.contains(c.id)) s.chars.add(c.id); }
        }
    }

    private static boolean isNarrator(String w) {
        String t = w.trim().toLowerCase(Locale.ROOT);
        return t.startsWith("narrat") || t.contains("सूत्रधार") || t.contains("कथावाचक") || t.equals("वाचक") || t.equals("voice");
    }

    private static int ageWord(String s) {
        String t = s.toLowerCase(Locale.ROOT);
        Matcher m = Pattern.compile("(\\d+)").matcher(t);
        if (m.find()) return Integer.parseInt(m.group(1));
        if (t.contains("child") || t.contains("kid")) return 10;
        if (t.contains("old") || t.contains("elder")) return 70;
        return 30;
    }

    private static String cap(String s) { return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1); }

    private static String first(JSONObject o, String... keys) {
        for (String k : keys) if (o.has(k) && !o.isNull(k)) return o.optString(k, "");
        return "";
    }

    static JSONObject obj(String reply) {
        if (reply == null) return null;
        String t = reply.replace("```json", "").replace("```", "").trim();
        int a = t.indexOf('{'), b = t.lastIndexOf('}');
        if (a < 0 || b <= a) return null;
        String js = t.substring(a, b + 1);
        for (int tries = 0; tries < 5; tries++) {
            try { return new JSONObject(js); }
            catch (Exception e) {
                // some free models repeat a key ("scenes" twice): keep the LAST one, like Android's own org.json does
                Matcher m = Pattern.compile("Duplicate key \"([^\"]+)\"").matcher(String.valueOf(e.getMessage()));
                if (!m.find()) return null;
                String k = "\"" + m.group(1) + "\"";
                int at = js.indexOf(k + ":");
                if (at < 0) at = js.indexOf(k + " :");
                if (at < 0) return null;
                js = js.substring(0, at) + "\"" + m.group(1) + "_dup" + tries + "\"" + js.substring(at + k.length());
            }
        }
        return null;
    }

    /** Drops Devanagari / non-latin text (the image services understand English only). */
    static String englishOnly(String s) {
        if (s == null) return "";
        String t = s.replaceAll("[^\\x20-\\x7E]", " ").replaceAll("\\s+", " ").replaceAll("\\s+([,.;:])", "$1").trim();
        t = t.replaceAll("^[,.;: ]+", "").replaceAll("\\( *\\)", "").replaceAll("\\s+", " ").trim();
        return t.matches(".*[A-Za-z]{2,}.*") ? t : "";
    }

    // ------------------------------------------------------------------ after parsing
    /** Makes the story renderable: a presenter for facts, at most 3 characters, every scene with a setting and an English prompt. */
    static void normalize(Story st, String topic) {
        if (st.title.isEmpty()) st.title = topic.length() > 40 ? topic.substring(0, 40) : topic;
        if (st.style.isEmpty()) st.style = st.story() ? STYLE_STORY : STYLE_FACTS;
        if (st.noCast) { st.chars.clear(); for (VideoPlan.Scene x : st.scenes) x.chars.clear(); }
        if (st.chars.isEmpty() && !st.noCast) {
            if (st.story()) {
                st.chars.add(new Character("raju", "राजू", "Raju", "male", 11, "thin, short black hair, big curious eyes", "yellow kurta and blue shorts"));
                st.chars.add(new Character("dadi", "दादी", "Dadi", "female", 70, "kind face, white hair in a bun, round glasses", "white saree with a red border"));
            } else {
                st.chars.add(new Character("meera", "मीरा", "Meera", "female", 26, "friendly smile, long black hair in a braid", "orange kurti and white dupatta"));
            }
        }
        String bgTopic = CartoonLayout.bgKind(topic + " " + englishOnly(topic));
        for (int i = 0; i < st.scenes.size(); i++) {
            VideoPlan.Scene s = st.scenes.get(i);
            if (s.setting.isEmpty()) s.setting = CartoonLayout.bgKind(s.prompt + " " + s.text).equals("park") ? bgTopic : CartoonLayout.bgKind(s.prompt + " " + s.text);
            if (s.time.isEmpty()) s.time = CartoonLayout.isNight(s.prompt + " " + s.text + " " + topic) ? "night" : "day";
            if (s.chars.isEmpty() && !st.noCast) {
                // facts: the presenter is in every scene; story: the first two characters
                for (Character c : st.chars) { s.chars.add(c.id); if (!st.story() || s.chars.size() >= 2) break; }
            }
            if (s.prompt.isEmpty()) s.prompt = defaultPrompt(st, s);
            if (s.lines.isEmpty()) s.lines.add(new Line("narrator", s.text));
        }
    }

    private static String defaultPrompt(Story st, VideoPlan.Scene s) {
        StringBuilder sb = new StringBuilder();
        List<Character> cs = sceneChars(st, s);
        for (Character c : cs) { if (sb.length() > 0) sb.append(" and "); sb.append(c.enName); }
        if (sb.length() == 0) sb.append("A scene");
        sb.append(" in ").append(s.setting.isEmpty() ? "an Indian town" : "an Indian " + s.setting).append(", ").append("night".equals(s.time) ? "at night" : "daytime");
        if (!s.action.isEmpty()) sb.append(", ").append(s.action);
        return sb.toString();
    }

    static List<Character> sceneChars(Story st, VideoPlan.Scene s) {
        List<Character> out = new ArrayList<>();
        for (String id : s.chars) { Character c = st.find(id); if (c != null && !out.contains(c) && out.size() < 3) out.add(c); }
        return out;
    }

    // ------------------------------------------------------------------ image prompt + seed
    /** The full prompt for one scene: style + what happens + every character's sheet (same words in every scene) + guards. */
    static String imagePrompt(Story st, VideoPlan.Scene s, boolean vertical) {
        StringBuilder p = new StringBuilder();
        p.append(st.style).append(". ");
        p.append(s.prompt.isEmpty() ? defaultPrompt(st, s) : s.prompt);
        if (!s.setting.isEmpty() && !p.toString().toLowerCase(Locale.ROOT).contains(s.setting)) p.append(", setting: ").append(s.setting);
        if ("night".equals(s.time) && !p.toString().toLowerCase(Locale.ROOT).contains("night")) p.append(", at night");
        p.append(". ");
        List<Character> cs = sceneChars(st, s);
        if (!cs.isEmpty() && st.story()) {
            p.append("Characters: ");
            for (int i = 0; i < cs.size(); i++) { if (i > 0) p.append("; "); p.append(cs.get(i).sheet()); }
            p.append(". Same character design in every scene, expressive faces, full body. ");
        }
        p.append(vertical ? "Vertical 9:16 composition. " : "Wide 16:9 composition. ");
        p.append("No text, no letters, no watermark.");
        String out = p.toString().replaceAll("\\s+", " ").trim();
        return out.length() > 900 ? out.substring(0, 900) : out;
    }

    /** One seed per main character (the first in the scene) so the same face comes back; story-wide otherwise. */
    static int seedFor(Story st, VideoPlan.Scene s) {
        List<Character> cs = sceneChars(st, s);
        if (!cs.isEmpty()) return cs.get(0).seed();
        return Math.abs(st.title.hashCode() % 900000) + 1000;
    }

    /** Free Pollinations image URL (no key: 1 picture per ~45 s per IP; a key in Settings lifts the limit). */
    static String pollinationsUrl(String prompt, int w, int h, int seed, boolean withKey) {
        String enc;
        try { enc = java.net.URLEncoder.encode(prompt, "UTF-8").replace("+", "%20"); } catch (Exception e) { enc = prompt.replace(" ", "%20"); }
        return (withKey ? "https://gen.pollinations.ai/image/" : "https://image.pollinations.ai/prompt/") + enc
                + "?width=" + w + "&height=" + h + "&seed=" + seed + "&nologo=true" + (withKey ? "&model=flux" : "");
    }

    /** Image size to ask for: smaller is faster and is upscaled on the phone anyway. */
    static int[] requestSize(boolean vertical) { return vertical ? new int[]{576, 1024} : new int[]{1024, 576}; }

    private static final Pattern RETRY = Pattern.compile("(?i)retry after (\\d+)\\s*s");

    /** Seconds to wait from a Retry-After header or the Pollinations "Retry after 37s" message; -1 when unknown. */
    static int retryAfter(String header, String body) {
        try { if (header != null && !header.trim().isEmpty()) return Math.max(0, Integer.parseInt(header.trim())); } catch (Exception ignored) { }
        if (body != null) { Matcher m = RETRY.matcher(body); if (m.find()) return Integer.parseInt(m.group(1)); }
        return -1;
    }

    private static final String[] STOP = {"a", "an", "the", "of", "in", "on", "at", "and", "with", "to", "is", "are", "his", "her", "their", "its",
            "for", "from", "by", "into", "shot", "photo", "image", "picture", "illustration", "close", "up", "view", "wide", "angle", "showing", "no", "text"};

    /** 2-4 English keywords for a stock-photo search ("An old haunted haveli at night" → "old haunted haveli night"). */
    static String keywords(VideoPlan.Scene s, String topicEn) {
        String src = !s.search.isEmpty() ? s.search : !s.prompt.isEmpty() ? s.prompt : topicEn;
        String t = englishOnly(src).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ");
        StringBuilder sb = new StringBuilder();
        int n = 0;
        outer:
        for (String w : t.split("\\s+")) {
            if (w.length() < 2) continue;
            for (String x : STOP) if (x.equals(w)) continue outer;
            if (sb.length() > 0) sb.append(' ');
            sb.append(w);
            if (++n >= (s.search.isEmpty() ? 3 : 4)) break;
        }
        return sb.toString();
    }

    /** Order in which scenes get AI pictures: first, last, then the middles — so a time budget leaves no long stretch without one. */
    static List<Integer> spreadOrder(int n) {
        List<Integer> out = new ArrayList<>();
        if (n <= 0) return out;
        out.add(0);
        if (n > 1) out.add(n - 1);
        List<int[]> gaps = new ArrayList<>();
        gaps.add(new int[]{0, n - 1});
        while (out.size() < n) {
            List<int[]> next = new ArrayList<>();
            for (int[] g : gaps) {
                if (g[1] - g[0] < 2) continue;
                int m = (g[0] + g[1]) / 2;
                if (!out.contains(m)) out.add(m);
                next.add(new int[]{g[0], m});
                next.add(new int[]{m, g[1]});
            }
            if (next.isEmpty()) break;
            gaps = next;
        }
        for (int i = 0; i < n; i++) if (!out.contains(i)) out.add(i);
        return out;
    }

    // ------------------------------------------------------------------ voices
    /** {pitch, rate} for a speaker: narrator 1.0; men lower, women higher, children highest, elders slower. */
    static float[] voiceFor(Character c) {
        if (c == null) return new float[]{1.0f, 0.95f};
        boolean f = c.female();
        switch (c.type) {
            case "child": return new float[]{f ? 1.55f : 1.4f, 1.02f};
            case "old": return new float[]{f ? 1.12f : 0.72f, 0.86f};
            default: return new float[]{f ? 1.28f : 0.82f, 0.95f};
        }
    }

    /** Sets each line's start/length from its audio length; @return the scene's narration length. */
    static double layoutLines(List<Line> lines, double[] lineSec) {
        double t = 0;
        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            l.start = t;
            l.dur = i < lineSec.length ? lineSec[i] : 0;
            t += l.dur;
            if (i + 1 < lines.size()) t += LINE_GAP;
        }
        return t;
    }

    /** Index of the line being spoken at tNarr (seconds since narration start), -1 in a gap / before / after. */
    static int lineAt(List<Line> lines, double tNarr) {
        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            if (tNarr >= l.start && tNarr < l.start + l.dur) return i;
        }
        return -1;
    }

    // ------------------------------------------------------------------ subtitles with speaker names
    static final class Sub {
        final String who, text; final double t0, t1;
        Sub(String who, String text, double t0, double t1) { this.who = who; this.text = text; this.t0 = t0; this.t1 = t1; }
        String shown() { return who == null || who.isEmpty() ? text : who + ": " + text; }
    }

    /** Subtitle chunks for a scene with the speaker's Hindi name on each character line (narrator: no name). Times are narration-relative. */
    static List<Sub> subs(VideoPlan.Scene s, Story st, int maxChars) {
        List<Sub> out = new ArrayList<>();
        for (Line l : s.lines) {
            Character c = st == null ? null : st.find(l.who);
            String name = c == null ? "" : c.name;
            List<String> ch = VideoPlan.chunks(l.text, Math.max(10, maxChars - (name.isEmpty() ? 0 : name.length() + 2)));
            int total = 0;
            for (String x : ch) total += x.length() + 1;
            double acc = 0;
            for (String x : ch) {
                double len = l.dur <= 0 ? 0 : l.dur * (x.length() + 1) / Math.max(1, total);
                out.add(new Sub(name, x, l.start + acc, l.start + acc + len));
                acc += len;
            }
        }
        return out;
    }

    /** Which subtitle shows at tNarr: the one being spoken, else the last one started (stays up in gaps), else the first. */
    static int subAt(List<Sub> subs, double tNarr) {
        if (subs.isEmpty()) return -1;
        int best = 0;
        for (int i = 0; i < subs.size(); i++) if (tNarr >= subs.get(i).t0) best = i;
        return best;
    }

    // ------------------------------------------------------------------ lip-sync loudness
    /** 16-bit PCM → loudness 0..1 at ENV_HZ (normalised to the clip's own peak, gated so silence is 0). */
    static float[] envelope(short[] pcm, int rate) {
        if (pcm == null || pcm.length == 0 || rate <= 0) return new float[0];
        int win = Math.max(1, rate / ENV_HZ);
        int n = (pcm.length + win - 1) / win;
        float[] e = new float[n];
        float peak = 1;
        for (int i = 0; i < n; i++) {
            double sum = 0;
            int a = i * win, b = Math.min(pcm.length, a + win);
            for (int k = a; k < b; k++) sum += (double) pcm[k] * pcm[k];
            e[i] = (float) Math.sqrt(sum / Math.max(1, b - a));
            peak = Math.max(peak, e[i]);
        }
        for (int i = 0; i < n; i++) {
            float v = e[i] / peak;
            e[i] = v < 0.08f ? 0f : Math.min(1f, (v - 0.08f) / 0.6f);
        }
        return e;
    }

    // ------------------------------------------------------------------ offline story (no AI answered)
    /** A small but complete story/explainer with characters, so a video can always be made. */
    static Story offline(String topic, boolean story) {
        Story st = new Story();
        st.kind = story ? "story" : "facts";
        st.title = topic.length() > 40 ? topic.substring(0, 40) : topic;
        String place = CartoonLayout.bgKind(topic);
        boolean night = CartoonLayout.isNight(topic) || topic.contains("रहस्य") || topic.contains("भूत");
        if (story) {
            st.style = STYLE_STORY;
            st.chars.add(new Character("raju", "राजू", "Raju", "male", 11, "thin, short black hair, big curious eyes", "yellow kurta and blue shorts"));
            st.chars.add(new Character("meena", "मीना", "Meena", "female", 10, "two braids, bright eyes", "pink frock with white dots"));
            st.chars.add(new Character("dadi", "दादी", "Dadi", "female", 70, "kind face, white hair in a bun, round glasses", "white saree with a red border"));
            String[][] sc = {
                    {"village", "day", "narrator|एक छोटे से गाँव में राजू और मीना रहते थे।", "raju|मीना, आज दादी हमें " + topic + " के बारे में बताएँगी!", "happy",
                            "Raju and Meena chatting happily in a sunny Indian village lane"},
                    {"house", "day", "meena|सच में? चलो जल्दी दादी के पास चलते हैं!", "", "walk", "Meena and Raju running excitedly towards a small village house"},
                    {"room", night ? "night" : "day", "dadi|बच्चो, आओ बैठो। आज मैं तुम्हें एक अनोखी कहानी सुनाती हूँ।", "", "talk",
                            "Dadi sitting on a wooden cot telling a story to Raju in a cosy room lit by a lamp"},
                    {place, night ? "night" : "day", "narrator|दादी ने कहानी शुरू की — " + topic + "।", "raju|फिर क्या हुआ दादी?", "surprised",
                            "Raju and Meena looking amazed at a mysterious old " + place + ", wide shot"},
                    {place, night ? "night" : "day", "dadi|जो डर के आगे हिम्मत रखता है, सच उसी को दिखता है।", "meena|मुझे भी हिम्मत वाली बनना है!", "think",
                            "Dadi raising a finger wisely while Meena listens thoughtfully, close-up"},
                    {"village", "day", "narrator|उस दिन राजू और मीना ने सीखा कि हिम्मत और सच्चाई सबसे बड़ी ताक़त है।", "raju|धन्यवाद दादी!", "happy",
                            "Raju and Meena waving happily in the village at golden sunset"}};
            for (String[] r : sc) {
                VideoPlan.Scene s = new VideoPlan.Scene();
                s.setting = r[0]; s.time = r[1]; s.action = r[4]; s.prompt = r[5];
                for (int k = 2; k <= 3; k++) {
                    if (r[k].isEmpty()) continue;
                    String[] p = r[k].split("\\|", 2);
                    s.lines.add(new Line(p[0], p[1]));
                    if (!"narrator".equals(p[0]) && !s.chars.contains(p[0])) s.chars.add(p[0]);
                }
                if (s.chars.isEmpty()) { s.chars.add("raju"); s.chars.add("meena"); }
                if (s.chars.size() == 1) s.chars.add("dadi".equals(s.chars.get(0)) ? "raju" : "meena");
                StringBuilder all = new StringBuilder();
                for (Line l : s.lines) { if (all.length() > 0) all.append(' '); all.append(l.text); }
                s.text = all.toString();
                st.scenes.add(s);
            }
        } else {
            st.style = STYLE_FACTS;
            st.chars.add(new Character("meera", "मीरा", "Meera", "female", 26, "friendly smile, long black hair in a braid", "orange kurti and white dupatta"));
            String[] t = {"नमस्ते! आज हम बात करेंगे — " + topic + "।",
                    "इस विषय के बारे में जानना हम सबके लिए उपयोगी है।",
                    "इंटरनेट मिलने पर मित्र अस्त्र इस पर और भी जानकारी वाला वीडियो बना देगा।",
                    "देखने के लिए धन्यवाद! ऐसे और वीडियो के लिए मित्र अस्त्र से कहिए।"};
            for (String x : t) {
                VideoPlan.Scene s = new VideoPlan.Scene();
                s.setting = place; s.time = night ? "night" : "day"; s.action = "talk";
                s.lines.add(new Line("meera", x));
                s.chars.add("meera");
                s.text = x;
                st.scenes.add(s);
            }
        }
        normalize(st, topic);
        return st;
    }

    /** Short line per scene for the result card / description file. */
    static String sourcesText(List<VideoPlan.Scene> scenes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < scenes.size(); i++) {
            VideoPlan.Scene s = scenes.get(i);
            sb.append("दृश्य ").append(i + 1).append(": ").append(s.source.isEmpty() ? SRC_CARTOON : s.source).append('\n');
        }
        return sb.toString().trim();
    }

    /** "4 AI चित्र • 3 कार्टून दृश्य" */
    static String sourceSummary(List<VideoPlan.Scene> scenes) {
        Map<String, Integer> n = new HashMap<>();
        for (VideoPlan.Scene s : scenes) {
            String k = s.source.startsWith("AI") ? "AI चित्र" : s.source.startsWith("फ़ोटो") ? "फ़ोटो" : "कार्टून दृश्य (किरदारों के साथ)";
            Integer v = n.get(k);
            n.put(k, v == null ? 1 : v + 1);
        }
        StringBuilder sb = new StringBuilder();
        for (String k : new String[]{"AI चित्र", "फ़ोटो", "कार्टून दृश्य (किरदारों के साथ)"}) {
            Integer v = n.get(k);
            if (v == null) continue;
            if (sb.length() > 0) sb.append(" • ");
            sb.append(v).append(' ').append(k);
        }
        return sb.toString();
    }
}
