package com.mynewsagent.core

enum class Lang { EN, BN }

/** A ready-made interest. The description is what articles are compared with, so it is a full sentence. */
data class InterestIdea(val group: String, val name: String, val description: String, val keywords: List<String>)

data class SiteIdea(val group: String, val name: String, val url: String, val note: String? = null)

/** Everything the user can pick instead of typing. The first [COMMON] interests are shown before "View more". */
object Suggestions {
    fun interests(lang: Lang): List<InterestIdea> = if (lang == Lang.BN) bangla else english
    fun sites(lang: Lang): List<SiteIdea> = if (lang == Lang.BN) banglaSites else englishSites
    fun excluded(lang: Lang): List<String> = if (lang == Lang.BN) banglaExcluded else englishExcluded

    const val COMMON = 20
    const val BANGLADESH = "Bangladesh"
    const val INTERNATIONAL = "International"
    private const val REFUSED = "Popular, but refused the app when we tested"
    private const val UNTESTED = "Not tested yet. The preview will show if it works."

    fun languageOf(text: String): Lang? = when {
        text.any { it in '\u0980'..'\u09FF' } -> Lang.BN
        text.any { it in 'a'..'z' || it in 'A'..'Z' } -> Lang.EN
        else -> null
    }

    /** Keywords for the ideas closest to what the user has written so far, best first. Empty when nothing is close. */
    fun keywordsFor(name: String, description: String): List<String> {
        val written = Text.clean("$name $description").lowercase()
        val ideas = interests(languageOf(written) ?: return emptyList())
        return ideas.map { idea ->
            val hits = idea.keywords.count { it.lowercase() in written }
            idea to (if (idea.name.lowercase() in written) 5 else 0) + hits
        }.filter { it.second > 0 }.sortedByDescending { it.second }.take(2).flatMap { it.first.keywords }.distinct()
    }

    private fun idea(group: String, name: String, description: String, keywords: String) =
        InterestIdea(group, Text.clean(name), Text.clean(description), keywords.split(',').map(Text::clean))

    private val english = listOf(
        idea("Money", "Digital payments", "I follow changes to mobile wallets, QR payments and digital banking that affect people and shops.", "bKash, Nagad, Bangla QR, mobile banking, digital wallet"),
        idea("Money", "Bangladesh economy", "I want to know how the Bangladesh economy is doing: growth, inflation, reserves and the exchange rate.", "inflation, GDP, reserves, exchange rate, Bangladesh Bank"),
        idea("Technology", "Artificial intelligence", "I follow new artificial intelligence models, products and rules, and how people use them.", "AI, chatbot, machine learning, OpenAI, Anthropic"),
        idea("Sport", "Bangladesh cricket", "I follow the Bangladesh cricket team: matches, results, squads and player news.", "BCB, Tigers, Test match, ODI, T20"),
        idea("Public life", "Bangladesh politics", "I follow politics in Bangladesh: elections, parties, parliament and government decisions.", "election, parliament, cabinet, BNP, election commission"),
        idea("Work and study", "Jobs and recruitment", "I look for news about job openings, recruitment tests and changes in the job market in Bangladesh.", "job circular, recruitment, BCS, vacancy, salary"),
        idea("Public life", "World affairs", "I follow major world events: wars, diplomacy and elections in other countries.", "United Nations, ceasefire, sanctions, summit"),
        idea("Sport", "Football", "I follow international and club football: results, transfers and tournaments.", "FIFA, World Cup, Champions League, Premier League"),
        idea("Work and study", "Education and exams", "I follow school and university news in Bangladesh: admissions, exams, results and rules.", "HSC, SSC, admission test, university, results"),
        idea("Life", "Health", "I follow health news: outbreaks, hospitals, medicines and practical medical advice.", "dengue, vaccine, hospital, WHO"),
        idea("Public life", "Weather and disasters", "I want warnings and news about cyclones, floods, heat and heavy rain in Bangladesh.", "cyclone, flood, heatwave, BMD, warning"),
        idea("Money", "Market prices", "I follow the prices of food and daily goods in Bangladesh, such as rice, onions and cooking oil.", "rice price, onion, cooking oil, TCB"),
        idea("Money", "Share market", "I follow the Dhaka share market: new listings, trading rules, company results and investors.", "DSE, CSE, IPO, BSEC, dividend"),
        idea("Money", "Gold and fuel prices", "I want to know when the price of gold, fuel, gas or electricity changes in Bangladesh.", "gold price, fuel price, LPG, electricity tariff"),
        idea("Technology", "Phones and gadgets", "I follow new smartphones, laptops and gadgets, with prices and reviews.", "smartphone, Android, iPhone, Samsung, review"),
        idea("Life", "Film and television", "I follow new films, series and drama, including Bangladeshi cinema and streaming.", "Netflix, Dhallywood, Chorki, trailer"),
        idea("Public life", "Dhaka traffic and transport", "I follow traffic, metro rail, roads and railways in Dhaka and across Bangladesh.", "metro rail, traffic, expressway, railway"),
        idea("Work and study", "Study abroad and visas", "I follow scholarships, student visas and immigration rules for people from Bangladesh.", "scholarship, student visa, IELTS, immigration"),
        idea("Work and study", "Overseas work and remittances", "I follow news for Bangladeshi workers abroad: labour markets, rules and sending money home.", "remittance, migrant workers, manpower, Saudi Arabia, Malaysia"),
        idea("Life", "Farming", "I follow farming in Bangladesh: crops, prices, seeds, fertiliser and weather for farmers.", "paddy, fertiliser, harvest, fisheries"),
        idea("Money", "Tax and customs", "I follow income tax, VAT and customs rules in Bangladesh and the deadlines that affect me.", "income tax, VAT, NBR, tax return, customs duty"),
        idea("Money", "Garments and exports", "I follow Bangladesh's garment industry and exports: orders, wages, tariffs and factories.", "RMG, BGMEA, export, tariff, wages"),
        idea("Money", "Startups", "I follow startups: funding, new products and founders, especially in Bangladesh and South Asia.", "startup, funding, venture capital, founder"),
        idea("Technology", "Cyber security", "I follow data leaks, online fraud and software flaws that I should protect myself from.", "data breach, hacking, malware, phishing"),
        idea("Technology", "Software development", "I follow news for programmers: languages, frameworks, tools and important releases.", "programming, open source, Android, developer"),
        idea("Technology", "Space and science", "I follow discoveries in science and missions to space.", "NASA, SpaceX, satellite, research"),
        idea("Sport", "Bangladesh football", "I follow football in Bangladesh: the national teams, the league and SAFF tournaments.", "BFF, SAFF, Bangladesh Premier League"),
        idea("Public life", "Climate and environment", "I follow climate change, air pollution, rivers and nature, especially in Bangladesh.", "climate change, air pollution, river erosion, COP"),
        idea("Life", "Travel", "I look for travel news: places to visit, flights, costs and visa-free destinations.", "Cox's Bazar, tourism, airline, Biman"),
    )

    private val bangla = listOf(
        idea("অর্থ", "ডিজিটাল পেমেন্ট", "মোবাইল ওয়ালেট, কিউআর পেমেন্ট ও ডিজিটাল ব্যাংকিংয়ের যেসব পরিবর্তন মানুষ ও দোকানকে প্রভাবিত করে, আমি সেসব খবর অনুসরণ করি।", "বিকাশ, নগদ, বাংলা কিউআর, মোবাইল ব্যাংকিং, ডিজিটাল ব্যাংক"),
        idea("অর্থ", "বাংলাদেশের অর্থনীতি", "বাংলাদেশের অর্থনীতি কেমন চলছে, অর্থাৎ প্রবৃদ্ধি, মূল্যস্ফীতি, রিজার্ভ ও ডলারের দরের খবর আমি জানতে চাই।", "মূল্যস্ফীতি, জিডিপি, রিজার্ভ, ডলারের দাম, বাংলাদেশ ব্যাংক"),
        idea("প্রযুক্তি", "কৃত্রিম বুদ্ধিমত্তা", "কৃত্রিম বুদ্ধিমত্তার নতুন মডেল, পণ্য ও নিয়ম এবং মানুষ কীভাবে তা ব্যবহার করছে, সেসব খবর আমি অনুসরণ করি।", "এআই, চ্যাটবট, চ্যাটজিপিটি, কৃত্রিম বুদ্ধিমত্তা"),
        idea("খেলা", "বাংলাদেশের ক্রিকেট", "বাংলাদেশ ক্রিকেট দলের ম্যাচ, ফলাফল, দল নির্বাচন ও খেলোয়াড়দের খবর আমি অনুসরণ করি।", "বিসিবি, টেস্ট, ওয়ানডে, টি-টোয়েন্টি, বিপিএল"),
        idea("দেশ ও বিশ্ব", "বাংলাদেশের রাজনীতি", "বাংলাদেশের রাজনীতি, নির্বাচন, রাজনৈতিক দল, সংসদ ও সরকারের সিদ্ধান্তের খবর আমি অনুসরণ করি।", "নির্বাচন, সংসদ, মন্ত্রিসভা, বিএনপি, নির্বাচন কমিশন"),
        idea("কাজ ও পড়াশোনা", "চাকরি ও নিয়োগ", "চাকরির বিজ্ঞপ্তি, নিয়োগ পরীক্ষা ও চাকরির বাজারের পরিবর্তনের খবর আমি খুঁজি।", "নিয়োগ বিজ্ঞপ্তি, বিসিএস, পিএসসি, নিয়োগ পরীক্ষা"),
        idea("দেশ ও বিশ্ব", "বিশ্ব সংবাদ", "যুদ্ধ, কূটনীতি ও অন্য দেশের নির্বাচনসহ বিশ্বের বড় ঘটনার খবর আমি অনুসরণ করি।", "জাতিসংঘ, যুদ্ধবিরতি, নিষেধাজ্ঞা, গাজা, ইউক্রেন"),
        idea("খেলা", "ফুটবল", "আন্তর্জাতিক ও ক্লাব ফুটবলের ফলাফল, দলবদল ও টুর্নামেন্টের খবর আমি অনুসরণ করি।", "ফিফা, বিশ্বকাপ, চ্যাম্পিয়নস লিগ, আর্জেন্টিনা, ব্রাজিল"),
        idea("কাজ ও পড়াশোনা", "শিক্ষা ও পরীক্ষা", "স্কুল, কলেজ ও বিশ্ববিদ্যালয়ের ভর্তি, পরীক্ষা, ফলাফল ও নিয়মের খবর আমি অনুসরণ করি।", "এইচএসসি, এসএসসি, ভর্তি পরীক্ষা, ফলাফল"),
        idea("জীবন", "স্বাস্থ্য", "রোগের প্রাদুর্ভাব, হাসপাতাল, ওষুধ ও স্বাস্থ্য পরামর্শের খবর আমি পড়তে চাই।", "ডেঙ্গু, টিকা, হাসপাতাল, স্বাস্থ্য অধিদপ্তর"),
        idea("দেশ ও বিশ্ব", "আবহাওয়া ও দুর্যোগ", "ঘূর্ণিঝড়, বন্যা, তাপপ্রবাহ ও ভারী বৃষ্টির সতর্কতা ও খবর আমি জানতে চাই।", "ঘূর্ণিঝড়, বন্যা, তাপপ্রবাহ, আবহাওয়া অধিদপ্তর"),
        idea("অর্থ", "বাজারদর", "চাল, পেঁয়াজ, ভোজ্যতেলসহ নিত্যপণ্যের দামের খবর আমি অনুসরণ করি।", "চালের দাম, পেঁয়াজ, ভোজ্যতেল, টিসিবি"),
        idea("অর্থ", "শেয়ারবাজার", "শেয়ারবাজারে নতুন কোম্পানি, লেনদেনের নিয়ম, কোম্পানির মুনাফা ও বিনিয়োগকারীদের খবর আমি অনুসরণ করি।", "ডিএসই, সিএসই, আইপিও, বিএসইসি, লভ্যাংশ"),
        idea("অর্থ", "সোনা ও জ্বালানির দাম", "দেশে সোনা, জ্বালানি তেল, গ্যাস বা বিদ্যুতের দাম কখন বদলায়, আমি তা জানতে চাই।", "সোনার দাম, জ্বালানি তেল, এলপিজি, বিদ্যুতের দাম"),
        idea("প্রযুক্তি", "ফোন ও গ্যাজেট", "নতুন স্মার্টফোন, ল্যাপটপ ও গ্যাজেটের দাম ও পর্যালোচনার খবর আমি পড়তে চাই।", "স্মার্টফোন, আইফোন, অ্যান্ড্রয়েড, স্যামসাং"),
        idea("জীবন", "চলচ্চিত্র ও নাটক", "নতুন সিনেমা, ওয়েব সিরিজ ও নাটকের খবর আমি পড়তে চাই।", "ঢালিউড, নেটফ্লিক্স, চরকি, ট্রেলার"),
        idea("দেশ ও বিশ্ব", "যানজট ও যোগাযোগ", "ঢাকা ও সারা দেশের যানজট, মেট্রোরেল, সড়ক ও রেলের খবর আমি অনুসরণ করি।", "মেট্রোরেল, যানজট, এক্সপ্রেসওয়ে, ট্রেন"),
        idea("কাজ ও পড়াশোনা", "বিদেশে পড়াশোনা ও ভিসা", "বৃত্তি, শিক্ষার্থী ভিসা ও অভিবাসনের নিয়মের খবর আমি খুঁজি।", "বৃত্তি, শিক্ষার্থী ভিসা, আইইএলটিএস"),
        idea("কাজ ও পড়াশোনা", "প্রবাস ও রেমিট্যান্স", "প্রবাসী কর্মীদের শ্রমবাজার, নিয়মকানুন ও দেশে টাকা পাঠানোর খবর আমি অনুসরণ করি।", "রেমিট্যান্স, প্রবাসী আয়, শ্রমবাজার, সৌদি আরব, মালয়েশিয়া"),
        idea("জীবন", "কৃষি", "ফসল, সার, বীজ, মাছ চাষ ও কৃষকের দামের খবর আমি অনুসরণ করি।", "ধান, সার, ফলন, মাছ চাষ"),
        idea("অর্থ", "কর ও শুল্ক", "আয়কর, ভ্যাট ও শুল্কের নিয়ম এবং রিটার্ন জমার সময়সীমার খবর আমি অনুসরণ করি।", "আয়কর, ভ্যাট, এনবিআর, রিটার্ন, শুল্ক"),
        idea("অর্থ", "পোশাকশিল্প ও রপ্তানি", "বাংলাদেশের তৈরি পোশাকশিল্প ও রপ্তানির খবর, যেমন ক্রয়াদেশ, মজুরি, শুল্ক ও কারখানা, আমি অনুসরণ করি।", "তৈরি পোশাক, বিজিএমইএ, রপ্তানি, মজুরি"),
        idea("অর্থ", "স্টার্টআপ", "নতুন উদ্যোগ, বিনিয়োগ ও উদ্যোক্তাদের খবর আমি অনুসরণ করি।", "স্টার্টআপ, বিনিয়োগ, উদ্যোক্তা"),
        idea("প্রযুক্তি", "সাইবার নিরাপত্তা", "তথ্য ফাঁস, অনলাইন প্রতারণা ও সাইবার হামলার খবর আমি জানতে চাই, যাতে সতর্ক থাকতে পারি।", "সাইবার হামলা, হ্যাকিং, তথ্য ফাঁস, প্রতারণা"),
        idea("প্রযুক্তি", "বিজ্ঞান ও মহাকাশ", "বিজ্ঞানের নতুন আবিষ্কার ও মহাকাশ অভিযানের খবর আমি অনুসরণ করি।", "নাসা, স্পেসএক্স, গবেষণা, মহাকাশ"),
        idea("খেলা", "বাংলাদেশের ফুটবল", "বাংলাদেশের জাতীয় ফুটবল দল, নারী দল, ঘরোয়া লিগ ও সাফ টুর্নামেন্টের খবর আমি অনুসরণ করি।", "বাফুফে, সাফ, ফেডারেশন কাপ"),
        idea("দেশ ও বিশ্ব", "জলবায়ু ও পরিবেশ", "জলবায়ু পরিবর্তন, বায়ুদূষণ, নদী ও প্রকৃতির খবর আমি অনুসরণ করি।", "জলবায়ু পরিবর্তন, বায়ুদূষণ, নদীভাঙন"),
        idea("জীবন", "ভ্রমণ", "বেড়ানোর জায়গা, ফ্লাইট, খরচ ও ভিসার খবর আমি খুঁজি।", "কক্সবাজার, পর্যটন, বিমান, ফ্লাইট"),
    )

    private val englishExcluded = listOf("horoscope", "lottery", "betting", "sponsored", "celebrity gossip", "live blog", "quiz", "obituary", "crossword", "coupon", "casino")
    private val banglaExcluded = listOf("রাশিফল", "লটারি", "জুয়া", "কুইজ", "শোক সংবাদ", "আজকের রাশি", "ধর্ষণ", "আত্মহত্যা", "ক্যাসিনো").map(Text::clean)

    /** Widely read sites, 15 from Bangladesh and 5 international. An editorial choice, not a measured ranking. A note says what a test could not confirm. */
    val topSites = listOf(
        SiteIdea(BANGLADESH, "প্রথম আলো (Prothom Alo)", "https://www.prothomalo.com/"),
        SiteIdea(BANGLADESH, "বিডিনিউজ টোয়েন্টিফোর (bdnews24)", "https://bangla.bdnews24.com/"),
        SiteIdea(BANGLADESH, "The Daily Star", "https://www.thedailystar.net/"),
        SiteIdea(BANGLADESH, "মানবজমিন (Manab Zamin)", "https://www.mzamin.com/"),
        SiteIdea(BANGLADESH, "এনটিভি (NTV)", "https://www.ntvbd.com/"),
        SiteIdea(BANGLADESH, "চ্যানেল আই (Channel i)", "https://www.channelionline.com/rss.xml"),
        SiteIdea(BANGLADESH, "ঢাকা পোস্ট (Dhaka Post)", "https://www.dhakapost.com/"),
        SiteIdea(BANGLADESH, "বাংলানিউজ (Banglanews24)", "https://www.banglanews24.com/"),
        SiteIdea(BANGLADESH, "The Business Standard", "https://www.tbsnews.net/"),
        SiteIdea(BANGLADESH, "The Financial Express", "https://thefinancialexpress.com.bd/"),
        SiteIdea(BANGLADESH, "ঢাকা মেইল (Dhaka Mail)", "https://dhakamail.com/"),
        SiteIdea(BANGLADESH, "আজকের পত্রিকা (Ajker Patrika)", "https://www.ajkerpatrika.com/feed"),
        SiteIdea(BANGLADESH, "রাইজিংবিডি (Risingbd)", "https://www.risingbd.com/"),
        SiteIdea(BANGLADESH, "Prothom Alo English", "https://en.prothomalo.com/"),
        SiteIdea(BANGLADESH, "bdnews24 English", "https://bdnews24.com/"),
        SiteIdea(INTERNATIONAL, "BBC News", "https://feeds.bbci.co.uk/news/world/rss.xml", UNTESTED),
        SiteIdea(INTERNATIONAL, "Al Jazeera", "https://www.aljazeera.com/xml/rss/all.xml"),
        SiteIdea(INTERNATIONAL, "The Guardian", "https://www.theguardian.com/world/rss", UNTESTED),
        SiteIdea(INTERNATIONAL, "Euronews", "https://www.euronews.com/rss"),
        SiteIdea(INTERNATIONAL, "TechCrunch", "https://techcrunch.com/feed/"),
    )

    /** Popular sites that turned the app away when it was tested. Listed so the user can try, and never worked around. */
    val refusedSites = listOf(
        SiteIdea(REFUSED, "যুগান্তর (Jugantor)", "https://www.jugantor.com/"),
        SiteIdea(REFUSED, "কালের কণ্ঠ (Kaler Kantho)", "https://www.kalerkantho.com/"),
        SiteIdea(REFUSED, "বাংলাদেশ প্রতিদিন (Bangladesh Pratidin)", "https://www.bd-pratidin.com/"),
        SiteIdea(REFUSED, "সমকাল (Samakal)", "https://samakal.com/"),
        SiteIdea(REFUSED, "ইত্তেফাক (Ittefaq)", "https://www.ittefaq.com.bd/"),
        SiteIdea(REFUSED, "জাগো নিউজ (Jago News)", "https://www.jagonews24.com/"),
        SiteIdea(REFUSED, "বাংলা ট্রিবিউন (Bangla Tribune)", "https://www.banglatribune.com/"),
        SiteIdea(REFUSED, "যমুনা টিভি (Jamuna TV)", "https://www.jamuna.tv/"),
        SiteIdea(REFUSED, "Dhaka Tribune", "https://www.dhakatribune.com/"),
        SiteIdea(REFUSED, "New Age", "https://www.newagebd.net/"),
    )

    // Each address was read successfully by this app before it was added. See SitesTest.
    private val englishSites = listOf(
        SiteIdea("All news", "The Daily Star", "https://www.thedailystar.net/"),
        SiteIdea("All news", "The Business Standard", "https://www.tbsnews.net/"),
        SiteIdea("All news", "bdnews24", "https://bdnews24.com/"),
        SiteIdea("All news", "Prothom Alo English", "https://en.prothomalo.com/"),
        SiteIdea("All news", "Al Jazeera", "https://www.aljazeera.com/xml/rss/all.xml"),
        SiteIdea("Technology", "TechCrunch", "https://techcrunch.com/feed/"),
        SiteIdea("Business", "The Daily Star: Business", "https://www.thedailystar.net/business"),
        SiteIdea("Business", "The Business Standard: Economy", "https://www.tbsnews.net/economy"),
        SiteIdea("Business", "bdnews24: Business", "https://bdnews24.com/business"),
        SiteIdea("Business", "Prothom Alo English: Business", "https://en.prothomalo.com/business"),
        SiteIdea("Business", "Al Jazeera: Economy", "https://www.aljazeera.com/economy/"),
        SiteIdea("Bangladesh", "The Daily Star: Bangladesh", "https://www.thedailystar.net/news/bangladesh"),
        SiteIdea("Bangladesh", "The Business Standard: Bangladesh", "https://www.tbsnews.net/bangladesh"),
        SiteIdea("Bangladesh", "Prothom Alo English: Bangladesh", "https://en.prothomalo.com/bangladesh"),
        SiteIdea("Bangladesh", "bdnews24: Politics", "https://bdnews24.com/politics"),
        SiteIdea("Sport", "The Daily Star: Sports", "https://www.thedailystar.net/sports"),
        SiteIdea("Sport", "The Business Standard: Sports", "https://www.tbsnews.net/sports"),
        SiteIdea("Sport", "bdnews24: Cricket", "https://bdnews24.com/cricket"),
        SiteIdea("Sport", "Al Jazeera: Sports", "https://www.aljazeera.com/sports/"),
        SiteIdea("Technology", "TechCrunch: Artificial intelligence", "https://techcrunch.com/category/artificial-intelligence/"),
        SiteIdea("Technology", "TechCrunch: Startups", "https://techcrunch.com/category/startups/"),
        SiteIdea("Technology", "TechCrunch: Security", "https://techcrunch.com/category/security/"),
        SiteIdea("Technology", "The Business Standard: Tech", "https://www.tbsnews.net/tech"),
        SiteIdea("Technology", "bdnews24: Technology", "https://bdnews24.com/technology"),
        SiteIdea("Technology", "Al Jazeera: Science and technology", "https://www.aljazeera.com/tag/science-and-technology/"),
        SiteIdea("World", "bdnews24: World", "https://bdnews24.com/world"),
        SiteIdea("World", "Prothom Alo English: International", "https://en.prothomalo.com/international"),
        SiteIdea("World", "The Business Standard: World", "https://www.tbsnews.net/world"),
        SiteIdea("World", "Al Jazeera: Climate crisis", "https://www.aljazeera.com/climate-crisis"),
    )

    private val banglaSites = listOf(
        SiteIdea("সব খবর", "প্রথম আলো", "https://www.prothomalo.com/"),
        SiteIdea("সব খবর", "বিডিনিউজ টোয়েন্টিফোর", "https://bangla.bdnews24.com/"),
        SiteIdea("অর্থনীতি", "প্রথম আলো: বাণিজ্য", "https://www.prothomalo.com/business"),
        SiteIdea("খেলা", "প্রথম আলো: খেলা", "https://www.prothomalo.com/sports"),
        SiteIdea("সব খবর", "আজকের পত্রিকা", "https://www.ajkerpatrika.com/feed"),
        SiteIdea("সব খবর", "ঢাকা পোস্ট", "https://www.dhakapost.com/"),
        SiteIdea("সব খবর", "রাইজিংবিডি", "https://www.risingbd.com/"),
        SiteIdea("অর্থনীতি", "বিডিনিউজ: অর্থনীতি", "https://bangla.bdnews24.com/economy"),
        SiteIdea("অর্থনীতি", "ঢাকা পোস্ট: অর্থনীতি", "https://www.dhakapost.com/economy"),
        SiteIdea("অর্থনীতি", "আজকের পত্রিকা: বাণিজ্য", "https://www.ajkerpatrika.com/business"),
        SiteIdea("অর্থনীতি", "রাইজিংবিডি: অর্থনীতি", "https://www.risingbd.com/economics"),
        SiteIdea("খেলা", "প্রথম আলো: ক্রিকেট", "https://www.prothomalo.com/sports/cricket"),
        SiteIdea("খেলা", "বিডিনিউজ: খেলা", "https://bangla.bdnews24.com/sport"),
        SiteIdea("খেলা", "ঢাকা পোস্ট: খেলা", "https://www.dhakapost.com/sports"),
        SiteIdea("খেলা", "আজকের পত্রিকা: খেলা", "https://www.ajkerpatrika.com/sports"),
        SiteIdea("প্রযুক্তি", "প্রথম আলো: প্রযুক্তি", "https://www.prothomalo.com/technology"),
        SiteIdea("প্রযুক্তি", "বিডিনিউজ: প্রযুক্তি", "https://bangla.bdnews24.com/tech"),
        SiteIdea("প্রযুক্তি", "ঢাকা পোস্ট: প্রযুক্তি", "https://www.dhakapost.com/technology"),
        SiteIdea("প্রযুক্তি", "আজকের পত্রিকা: প্রযুক্তি", "https://www.ajkerpatrika.com/technology"),
        SiteIdea("দেশ ও রাজনীতি", "প্রথম আলো: বাংলাদেশ", "https://www.prothomalo.com/bangladesh"),
        SiteIdea("দেশ ও রাজনীতি", "প্রথম আলো: রাজনীতি", "https://www.prothomalo.com/politics"),
        SiteIdea("দেশ ও রাজনীতি", "বিডিনিউজ: রাজনীতি", "https://bangla.bdnews24.com/politics"),
        SiteIdea("বিশ্ব", "প্রথম আলো: বিশ্ব", "https://www.prothomalo.com/world"),
        SiteIdea("বিশ্ব", "বিডিনিউজ: বিশ্ব", "https://bangla.bdnews24.com/world"),
        SiteIdea("বিশ্ব", "ঢাকা পোস্ট: আন্তর্জাতিক", "https://www.dhakapost.com/international"),
        SiteIdea("চাকরি ও শিক্ষা", "প্রথম আলো: চাকরি", "https://www.prothomalo.com/chakri"),
        SiteIdea("চাকরি ও শিক্ষা", "প্রথম আলো: শিক্ষা", "https://www.prothomalo.com/education"),
        SiteIdea("চাকরি ও শিক্ষা", "ঢাকা পোস্ট: চাকরি", "https://www.dhakapost.com/jobs-career"),
        SiteIdea("চাকরি ও শিক্ষা", "ঢাকা পোস্ট: শিক্ষা", "https://www.dhakapost.com/education"),
        SiteIdea("বিনোদন", "প্রথম আলো: বিনোদন", "https://www.prothomalo.com/entertainment"),
    )
}
