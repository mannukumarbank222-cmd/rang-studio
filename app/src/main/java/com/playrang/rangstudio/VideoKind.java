package com.playrang.rangstudio;

/**
 * v6.1 video kinds (pure Java, unit tested): cartoon story, kids moral story, bhajan with lyrics, shayari / quotes,
 * news-style explainer, facts, motivational, birthday / festival wishes, product ad and a photo slideshow from the
 * user's gallery. Each kind steers the AI planner, the picture style, captions, background music and the offline
 * fallback; {@link #detect} routes voice commands ("भजन वीडियो बनाओ", "जन्मदिन का वीडियो बनाओ") to a kind.
 */
final class VideoKind {
    static final int MUSIC_CALM = 0, MUSIC_DEVOTIONAL = 1, MUSIC_HAPPY = 2, MUSIC_NEWS = 3;

    final String id, label;
    final boolean story;     // characters talk (cartoon scenes)
    final boolean lyrics;    // big centred captions (bhajan / shayari / quotes / wishes)
    final boolean voice;     // narration spoken (slideshow: music + captions only)
    final boolean noCast;    // no presenter drawn over the pictures
    final boolean vertical;  // default aspect when the user did not say (9:16 Shorts/Reels vs 16:9 YouTube)
    final int music;
    final String style, guide;
    final String[] words;

    private VideoKind(String id, String label, boolean story, boolean lyrics, boolean voice, boolean noCast, boolean vertical, int music,
                      String style, String guide, String... words) {
        this.id = id; this.label = label; this.story = story; this.lyrics = lyrics; this.voice = voice; this.noCast = noCast;
        this.vertical = vertical; this.music = music; this.style = style; this.guide = guide; this.words = words;
    }

    static final VideoKind AUTO = new VideoKind("auto", "✨ अपने-आप", false, false, true, false, true, MUSIC_CALM, "", "");
    static final VideoKind CARTOON = new VideoKind("cartoon", "🧸 कार्टून कहानी", true, false, true, false, true, MUSIC_HAPPY,
            "colourful 2D cartoon animation style, Indian characters, clean outlines, bright flat colours, expressive faces",
            "Video type: CARTOON STORY. kind=\"story\". 2-3 fun named cartoon characters with fixed looks who talk to each other; light humour; happy ending.",
            "कार्टून", "cartoon", "cartoons", "एनिमेशन", "animation", "एनिमेटेड", "animated");
    static final VideoKind KIDS = new VideoKind("kids", "👶 बच्चों की नैतिक कहानी", true, false, true, false, true, MUSIC_HAPPY,
            "children's storybook illustration, soft pastel colours, cute Indian characters, warm and friendly",
            "Video type: KIDS MORAL STORY (Panchatantra style) for children 4-10. kind=\"story\". Very simple Hindi, kind characters (children or animals),"
                    + " the last scene states the moral clearly: \"सीख: …\".",
            "बच्चों", "बच्चो", "बच्चे", "बच्चों के लिए", "बच्चों की", "kids", "kid", "children", "नैतिक", "moral", "सीख", "शिक्षाप्रद", "पंचतंत्र",
            "panchatantra", "बाल कहानी");
    static final VideoKind BHAJAN = new VideoKind("bhajan", "🙏 भजन / भक्ति (बोल के साथ)", false, true, true, true, true, MUSIC_DEVOTIONAL,
            "divine devotional painting, glowing golden light, temple, diya lamps, flowers, peaceful, Indian spiritual art",
            "Video type: DEVOTIONAL BHAJAN with lyrics. kind=\"facts\". Write ORIGINAL simple devotional lyric lines (no copyrighted song lyrics),"
                    + " 2 short rhyming lines per scene, narrator only; images: deity-inspired symbols, temple, diya, flowers (no text).",
            "भजन", "भक्ति", "भक्ति गीत", "आरती", "कीर्तन", "मंत्र", "चालीसा", "स्तुति", "वंदना", "bhajan", "bhakti", "aarti", "arti", "kirtan", "devotional",
            "mantra", "chalisa");
    static final VideoKind SHAYARI = new VideoKind("shayari", "✍️ शायरी / सुविचार", false, true, true, true, true, MUSIC_CALM,
            "cinematic moody background, soft bokeh lights, beautiful scenery, shallow depth of field, artistic",
            "Video type: SHAYARI / QUOTES. kind=\"facts\". Each scene = one ORIGINAL two-line shayari or quote in Hindi/Urdu style, narrator only;"
                    + " images: atmospheric scenery that matches the mood (no people's faces, no text).",
            "शायरी", "शायरियाँ", "shayari", "sayari", "कविता", "poem", "poetry", "quote", "quotes", "कोट्स", "सुविचार", "अनमोल वचन", "विचार", "thoughts",
            "ग़ज़ल", "गजल", "ghazal");
    static final VideoKind NEWS = new VideoKind("news", "📰 न्यूज़ जैसा समझाने वाला", false, false, true, false, false, MUSIC_NEWS,
            "news report photograph, realistic, documentary, high detail",
            "Video type: NEWS-STYLE EXPLAINER. kind=\"facts\". One anchor presenter. Start: \"नमस्कार…\", then what happened / why it matters /"
                    + " what next, neutral and factual, no made-up numbers; if unsure say so.",
            "न्यूज़", "न्यूज", "news", "समाचार", "खबर", "ख़बर", "खबरें", "explainer", "एक्सप्लेनर", "समझाओ", "समझाने वाला", "रिपोर्ट", "report");
    static final VideoKind FACTS = new VideoKind("facts", "🧠 तथ्य / ज्ञान", false, false, true, false, true, MUSIC_CALM, StoryPlan.STYLE_FACTS,
            "Video type: FACTS / KNOWLEDGE. kind=\"facts\". Hook question first, then one surprising, TRUE fact per scene, simple Hindi.",
            "तथ्य", "facts", "fact", "ज्ञान", "जानकारी", "रोचक", "रोचक बातें", "gk", "knowledge", "क्या आप जानते हैं", "इतिहास", "history", "science",
            "विज्ञान");
    static final VideoKind MOTIVATION = new VideoKind("motivation", "🔥 मोटिवेशनल", false, true, true, true, true, MUSIC_CALM,
            "cinematic inspiring photograph, sunrise, mountains, determined silhouette, golden hour, epic",
            "Video type: MOTIVATIONAL. kind=\"facts\". Strong, short, positive Hindi lines (one powerful line per scene), narrator only, end with a call to act.",
            "मोटिवेशन", "मोटिवेशनल", "motivation", "motivational", "प्रेरणा", "प्रेरक", "प्रेरणादायक", "inspiration", "inspirational", "हौसला", "हिम्मत");
    static final VideoKind WISH = new VideoKind("wish", "🎉 जन्मदिन / त्योहार शुभकामना", false, true, true, true, true, MUSIC_HAPPY,
            "festive celebration illustration, balloons, confetti, diyas and lights, bright joyful colours",
            "Video type: GREETING / WISHES (birthday, anniversary or festival as in the idea). kind=\"facts\". Warm personal Hindi wishes, use the person's"
                    + " name if given, narrator only, joyful; last scene: a big final wish.",
            "जन्मदिन", "जनमदिन", "बर्थडे", "birthday", "bday", "शुभकामना", "शुभकामनाएं", "शुभकामनाएँ", "बधाई", "मुबारक", "wishes", "wish", "greeting",
            "दिवाली", "दीपावली", "diwali", "होली", "holi", "ईद", "eid", "राखी", "रक्षाबंधन", "rakhi", "नया साल", "new year", "त्योहार", "festival",
            "सालगिरह", "anniversary", "छठ", "नवरात्रि", "navratri", "दशहरा", "लोहड़ी", "lohri", "बैसाखी", "क्रिसमस", "christmas");
    static final VideoKind AD = new VideoKind("ad", "🛍️ प्रोडक्ट विज्ञापन", false, false, true, true, true, MUSIC_HAPPY,
            "professional product advertisement photo, studio lighting, clean background, commercial photography",
            "Video type: PRODUCT AD (15-30 s feel). kind=\"facts\". Hook, problem, product as the solution, 2-3 benefits, clear call to action;"
                    + " no false claims, no prices unless given.",
            "विज्ञापन", "ऐड", "एड", "ad", "ads", "advertisement", "advert", "प्रचार", "promo", "promotion", "प्रोडक्ट", "product", "दुकान का",
            "dukan ka", "shop ka", "बिज़नेस", "business");
    static final VideoKind SLIDESHOW = new VideoKind("slideshow", "🖼️ मेरी फ़ोटो से स्लाइडशो", false, true, false, true, true, MUSIC_CALM, "", "",
            "स्लाइडशो", "स्लाइड शो", "slideshow", "slide show", "मेरी फोटो", "मेरी फोटोज", "मेरी तस्वीरों", "मेरी तस्वीरें", "गैलरी", "gallery",
            "फोटो से", "फोटोज से", "फोटो वाला", "तस्वीरों से", "photos se", "photo se", "my photos");

    /** Order shown in the video screen. */
    static final VideoKind[] ALL = {AUTO, CARTOON, KIDS, BHAJAN, SHAYARI, NEWS, FACTS, MOTIVATION, WISH, AD, SLIDESHOW};
    /** Detection priority (more specific first). */
    private static final VideoKind[] PRIORITY = {SLIDESHOW, WISH, BHAJAN, SHAYARI, AD, KIDS, CARTOON, NEWS, MOTIVATION, FACTS};

    static VideoKind byId(String id) {
        if (id != null) for (VideoKind k : ALL) if (k.id.equals(id)) return k;
        return AUTO;
    }

    static VideoKind detect(String text) {
        String t = CommandParser.norm(text);
        if (t.isEmpty()) return AUTO;
        for (VideoKind k : PRIORITY) if (CommandParser.has(t, k.words)) {
            // "हिम्मत की कहानी" / "इतिहास की कहानी" is a story, not a quotes or facts video
            if ((k == MOTIVATION || k == FACTS || k == NEWS) && StoryPlan.looksLikeStory(t)) return AUTO;
            return k;
        }
        return AUTO;
    }

    /** Slideshow: "मेरी फोटो से स्लाइडशो" carries no topic → "मेरी यादें" (used as title + first caption). Other kinds keep the words. */
    String topicFor(String topic) {
        String t = topic == null ? "" : topic.trim();
        if (this != SLIDESHOW) return t;
        String s = CommandParser.strip(CommandParser.norm(t), words, Router.VIDEO,
                new String[]{"से", "की", "के", "का", "वाला", "वाली", "se", "ki", "ke", "ka", "मेरी", "मेरे", "meri", "mere", "फोटो", "फोटोज", "photo", "photos"});
        return s.isEmpty() ? "मेरी यादें" : CommandParser.restore(t, s);
    }

    boolean storyMode(String topic) { return story || (this == AUTO && StoryPlan.looksLikeStory(topic)); }

    /** The idea as the AI planner sees it: the user's words plus this kind's instructions. */
    String plannerTopic(String topic) {
        String t = topic == null ? "" : topic.trim();
        if (guide.isEmpty()) return t;
        return t + "\n" + guide + (style.isEmpty() ? "" : " Picture style: " + style + ".");
    }

    /** "16:9" / "9:16" word in the request wins; then "short/reel" vs "long/youtube"; else this kind's default. */
    static boolean verticalFor(String fmt, VideoKind k) {
        if ("long".equals(fmt) || "wide".equals(fmt)) return false;
        if ("short".equals(fmt) || "tall".equals(fmt)) return true;
        return k == null || k.vertical;
    }

    /** "5 मिनट का वीडियो" → 5; no length word → 0 (short 15-60 s). Long videos are 2-10 minutes. */
    static int minutesFor(String raw) {
        String t = TimeParse.digitsFor(CommandParser.norm(raw == null ? "" : raw));
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d{1,2})\\s*(मिनट|मिनिट|minute|minutes|min|mins)").matcher(t);
        if (!m.find()) return 0;
        int v = Integer.parseInt(m.group(1));
        if (v <= 1) return 0;
        return Math.max(2, Math.min(10, v));
    }

    // ------------------------------------------------------------------ offline plans (no internet / AI busy / CI)
    private static final String[] SLIDE_LINES = {"ये पल हमेशा याद रहेंगे", "साथ बिताए खूबसूरत लम्हे", "हर तस्वीर एक कहानी कहती है", "यादें जो दिल के क़रीब हैं",
            "मुस्कुराहटों से भरे दिन", "अपनों के साथ हर पल ख़ास", "ये सफ़र यूँ ही चलता रहे", "दिल से — धन्यवाद"};

    String[] offlineLines(String topic) {
        String t = topic == null || topic.trim().isEmpty() ? "आज का विषय" : topic.trim();
        switch (id) {
            case "bhajan": return new String[]{"जय हो! आज का भजन — " + t + "।", "मन में श्रद्धा, होठों पे नाम, सुमिरन करो सुबह और शाम।",
                    "तेरी कृपा से रोशन जीवन, तेरे चरणों में अर्पित तन-मन।", "जो भी आए तेरे द्वार, पाए सुख और प्यार अपार।", "बोलो प्रेम से — जय जय जय!"};
            case "shayari": return new String[]{t, "ज़िंदगी हर पल कुछ सिखाती है, हर ठोकर नई राह दिखाती है।", "जो टूटकर भी मुस्कुराए, वही असली हौसला कहलाए।",
                    "दिल की बात लफ़्ज़ों में कहो, ख़ामोशी को भी आवाज़ दो।", "पसंद आए तो दोस्तों के साथ शेयर कीजिए।"};
            case "news": return new String[]{"नमस्कार, आज की ख़ास रिपोर्ट — " + t + "।", "सबसे पहले जानते हैं कि पूरा मामला क्या है।",
                    "इसका असर आम लोगों पर भी पड़ सकता है।", "इंटरनेट मिलने पर मित्र अस्त्र इस पर पूरी जानकारी वाला वीडियो बना देगा।", "ऐसी ही रिपोर्ट के लिए जुड़े रहिए। धन्यवाद।"};
            case "facts": return new String[]{"क्या आप जानते हैं — " + t + " से जुड़ी कुछ रोचक बातें?", "हर विषय के पीछे एक दिलचस्प कहानी छिपी होती है।",
                    "इंटरनेट मिलने पर मित्र अस्त्र इस पर असली तथ्यों वाला वीडियो बना देगा।", "ऐसे और रोचक वीडियो के लिए शेयर कीजिए।"};
            case "motivation": return new String[]{t, "हार मत मानो — हर बड़ी जीत छोटी कोशिश से शुरू होती है।", "जो सपने देखता है और मेहनत करता है, वक़्त उसका साथ देता है।",
                    "आज का एक कदम, कल की बड़ी मंज़िल।", "उठो, आगे बढ़ो — तुम कर सकते हो!"};
            case "wish": return new String[]{t + " — दिल से शुभकामनाएँ!", "आपका हर दिन खुशियों से भरा हो, हर सपना पूरा हो।",
                    "भगवान आपको अच्छी सेहत, सफलता और ढेर सारा प्यार दें।", "आप यूँ ही मुस्कुराते रहें, चमकते रहें।", "एक बार फिर — बहुत-बहुत शुभकामनाएँ!"};
            case "ad": return new String[]{"पेश है — " + t + "!", "आपकी ज़रूरत के लिए बढ़िया क्वालिटी और भरोसा।", "आज ही आज़माइए और फ़र्क़ ख़ुद देखिए।",
                    "अभी संपर्क करें — " + t + "!"};
            case "slideshow": return SLIDE_LINES;
            default: return new String[0];
        }
    }

    private static String settingFor(VideoKind k, String topic) {
        switch (k.id) {
            case "bhajan": return "temple";
            case "news": return "city";
            case "wish": return "house";
            case "ad": return "market";
            case "motivation": return "road";
            default: return CartoonLayout.bgKind(topic == null ? "" : topic);
        }
    }

    /** A complete plan without the network. Story kinds reuse the on-device cartoon story; slideshow: one scene per photo. */
    StoryPlan.Story offline(String topic, int photos) {
        if (storyMode(topic)) {
            StoryPlan.Story st = StoryPlan.offline(topic, true);
            if (!style.isEmpty()) st.style = style;
            if (this == KIDS && !st.scenes.isEmpty()) {
                VideoPlan.Scene last = st.scenes.get(st.scenes.size() - 1);
                last.lines.add(new StoryPlan.Line("narrator", "सीख: सच्चाई और हिम्मत से हर मुश्किल आसान हो जाती है।"));
                last.text = last.text + " सीख: सच्चाई और हिम्मत से हर मुश्किल आसान हो जाती है।";
            }
            return st;
        }
        String[] lines = offlineLines(topic);
        if (lines.length == 0) return StoryPlan.offline(topic, false);
        StoryPlan.Story st = new StoryPlan.Story();
        st.kind = "facts";
        st.noCast = noCast;
        st.title = topic == null || topic.trim().isEmpty() ? label.replaceAll("^\\S+\\s+", "") : (topic.length() > 40 ? topic.substring(0, 40) : topic.trim());
        st.style = style.isEmpty() ? StoryPlan.STYLE_FACTS : style;
        int n = this == SLIDESHOW ? Math.max(1, photos) : lines.length;
        String place = settingFor(this, topic);
        for (int i = 0; i < n; i++) {
            String x = this == SLIDESHOW ? (i == 0 && topic != null && !topic.trim().isEmpty() ? topic.trim() : lines[i % lines.length]) : lines[i];
            VideoPlan.Scene s = new VideoPlan.Scene();
            s.setting = place;
            s.time = this == BHAJAN && i % 2 == 1 ? "night" : "day";
            s.action = "happy";
            s.lines.add(new StoryPlan.Line("narrator", x));
            s.text = x;
            s.prompt = englishScene(this, i);
            st.scenes.add(s);
        }
        StoryPlan.normalize(st, topic == null ? "" : topic);
        return st;
    }

    private static String englishScene(VideoKind k, int i) {
        String[][] p = {
                {"a glowing diya lamp in front of a temple at dawn", "flowers and incense in a temple courtyard", "temple bells and golden light", "devotees with folded hands, seen from behind"},
                {"moonlit lake with soft reflections", "rain drops on a window at dusk", "an empty bench under falling autumn leaves", "starry night sky over hills"},
                {"a modern news studio backdrop", "a busy Indian city street from above", "people reading newspapers at a tea stall", "a world map with glowing lines"},
                {"sunrise over mountains", "a runner on an empty road at dawn", "a person climbing a peak, silhouette", "a road stretching to the horizon"},
                {"birthday cake with candles and balloons", "colourful confetti and gift boxes", "diyas and fairy lights at a festive home", "fireworks in the night sky"},
                {"a product on a clean studio table with soft light", "happy customer smiling in a shop", "a gift-wrapped box with ribbons", "a shop front with bright lights"}};
        int row;
        switch (k.id) {
            case "bhajan": row = 0; break;
            case "shayari": row = 1; break;
            case "news": row = 2; break;
            case "motivation": row = 3; break;
            case "wish": row = 4; break;
            case "ad": row = 5; break;
            default: return "";
        }
        return p[row][i % p[row].length];
    }
}
