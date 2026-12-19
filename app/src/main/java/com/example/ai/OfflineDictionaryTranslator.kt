package com.example.ai

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "MegaBrainOffline"
private const val MEMORY_FILE_NAME = "mega_brain_memory.tsv"
private const val MEMORY_TMP_FILE_NAME = "mega_brain_memory.tsv.tmp"
private const val MAX_LEARNED_ENTRIES = 100_000

/**
 * Offline "Mega-Brain" Multilingual Translation & Transcript Intelligence Engine.
 * Combines:
 * 1. Persistent learned phrase memory (learns online translations for instant zero-latency offline reuse)
 * 2. Expanded built-in conversational/call/grammar vocabulary + big_dictionary.tsv
 * 3. Contraction expansion + morphological stemmer (English, Bangla, Hindi/Urdu, Spanish, Arabic)
 * 4. Sentence pattern templates ("my name is ...", "where is ...", "i am in/at ...", "i need/want ...")
 * 5. Dynamic longest N-gram (5-gram -> 1-gram) phrase segmentation
 * 6. Native + Romanized script language detection (Bangla/bn_latn, Urdu/ur_latn, Hindi/hi_latn, etc.)
 */
object OfflineDictionaryTranslator {

    private val langCodes = listOf(
        "en", "bn", "bn_latn", "ur", "ur_latn", "ar", "hi", "hi_latn",
        "es", "fr", "de", "zh", "ja", "tr", "pt", "ko", "it", "ru"
    )

    private val langNameToCode = mapOf(
        "english" to "en",
        "bangla" to "bn",
        "bengali" to "bn",
        "urdu" to "ur",
        "arabic" to "ar",
        "hindi" to "hi",
        "spanish" to "es",
        "french" to "fr",
        "german" to "de",
        "chinese" to "zh",
        "japanese" to "ja",
        "turkish" to "tr",
        "portuguese" to "pt",
        "korean" to "ko",
        "italian" to "it",
        "russian" to "ru"
    )

    private val dictionaryMaps = mutableMapOf<String, MutableMap<String, Map<String, String>>>()
    private val learnedLock = Any()
    private val learnedMemory = object : LinkedHashMap<String, String>(2048, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean {
            return size > MAX_LEARNED_ENTRIES
        }
    }
    private val memoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var persistJob: Job? = null
    private val persistLock = Any()
    private var appFilesDir: File? = null

    @Volatile
    private var isWarmedUp = false
    @Volatile
    private var entryCount = 0

    private val builtInMegaCorpus: List<Map<String, String>> = listOf(
        row("i", "আমি", "ami", "میں", "main", "أنا", "मैं", "main", "yo", "je", "ich", "我", "私", "ben", "eu", "나", "io", "я"),
        row("you", "আপনি|তুমি", "apni|tumi", "آپ|تم", "aap|tum", "أنت", "आप|तुम", "aap|tum", "tú", "tu|vous", "du", "你", "あなた", "sen", "você", "당신", "tu", "ты"),
        row("he", "সে|তিনি", "she|tini", "وہ", "woh", "هو", "वह", "woh", "él", "il", "er", "他", "彼", "o", "ele", "그", "lui", "он"),
        row("she", "সে|তিনি", "she|tini", "وہ", "woh", "هي", "वह", "woh", "ella", "elle", "sie", "她", "彼女", "o", "ela", "그녀", "lei", "она"),
        row("we", "আমরা", "amra", "ہم", "hum", "نحن", "हम", "hum", "nosotros", "nous", "wir", "我们", "私たち", "biz", "nós", "우리", "noi", "мы"),
        row("they", "তারা", "tara", "وہ", "woh", "هم", "वे", "ve", "ellos", "ils", "sie", "他们", "彼ら", "onlar", "eles", "그들", "loro", "они"),
        row("my", "আমার", "amar", "میرا", "mera", "الخاص بي", "मेरा", "mera", "mi", "mon", "mein", "我的", "私の", "benim", "meu", "내", "mio", "мой"),
        row("your", "আপনার|তোমার", "apnar|tomar", "آپ کا", "aapka", "الخاص بك", "आपका", "aapka", "tu", "votre", "dein", "你的", "あなたの", "senin", "seu", "당신의", "tuo", "твой"),
        row("me", "আমাকে", "amake", "مجھے", "mujhe", "لي", "मुझे", "mujhe", "me", "moi", "mir", "我", "私に", "beni", "me", "나에게", "mi", "мне"),
        row("this", "এটা|এই", "eta|ei", "یہ", "yeh", "هذا", "यह", "yeh", "esto", "ce", "das", "这", "これ", "bu", "isto", "이것", "questo", "это"),
        row("that", "ওটা|সেই", "ota|shei", "وہ", "woh", "ذلك", "वह", "woh", "eso", "ça", "das", "那", "それ", "şu", "isso", "저것", "quello", "то"),
        row("what", "কী", "ki", "کیا", "kya", "ماذا", "क्या", "kya", "qué", "quoi", "was", "什么", "何", "ne", "o que", "무엇", "cosa", "что"),
        row("where", "কোথায়", "kothay", "کہاں", "kahan", "أين", "कहाँ", "kahan", "dónde", "où", "wo", "哪里", "どこ", "nerede", "onde", "어디", "dove", "где"),
        row("when", "কখন", "kokhon", "کب", "kab", "متى", "कब", "kab", "cuándo", "quand", "wann", "什么时候", "いつ", "ne zaman", "quando", "언제", "quando", "когда"),
        row("why", "কেন", "keno", "کیوں", "kyun", "لماذا", "क्यों", "kyon", "por qué", "pourquoi", "warum", "为什么", "なぜ", "neden", "por que", "왜", "perché", "почему"),
        row("how", "কেমন|কীভাবে", "kemon|kibhabe", "کیسے", "kaise", "كيف", "कैसे", "kaise", "cómo", "comment", "wie", "怎么", "どうやって", "nasıl", "como", "어떻게", "come", "как"),
        row("who", "কে", "ke", "کون", "kaun", "من", "कौन", "kaun", "quién", "qui", "wer", "谁", "誰", "kim", "quem", "누구", "chi", "кто"),
        row("here", "এখানে", "ekhane", "یہاں", "yahan", "هنا", "यहाँ", "yahan", "aquí", "ici", "hier", "这里", "ここ", "burada", "aqui", "여기", "qui", "здесь"),
        row("there", "ওখানে", "okhane", "وہاں", "wahan", "هناك", "वहाँ", "wahan", "allí", "là-bas", "dort", "那里", "そこ", "orada", "lá", "거기", "lì", "там"),
        row("now", "এখন", "ekhon", "ابھی", "abhi", "الآن", "अभी", "abhi", "ahora", "maintenant", "jetzt", "现在", "今", "şimdi", "agora", "지금", "adesso", "сейчас"),
        row("later", "পরে", "pore", "بعد میں", "baad mein", "لاحقا", "बाद में", "baad mein", "más tarde", "plus tard", "später", "稍后", "後で", "sonra", "depois", "나중에", "dopo", "позже"),
        row("today", "আজকে|আজ", "ajke|aj", "آج", "aaj", "اليوم", "आज", "aaj", "hoy", "aujourd'hui", "heute", "今天", "今日", "bugün", "hoje", "오늘", "oggi", "сегодня"),
        row("tomorrow", "আগামীকাল", "agamikal", "کل", "kal", "غدا", "कल", "kal", "mañana", "demain", "morgen", "明天", "明日", "yarın", "amanhã", "내일", "domani", "завтра"),
        row("yesterday", "গতকাল", "gotokal", "کل", "kal", "أمس", "कल", "kal", "ayer", "hier", "gestern", "昨天", "昨日", "dün", "ontem", "어제", "ieri", "вчера"),
        row("hello", "হ্যালো|নমস্কার|আসসালামু আলাইকুম", "hello|assalamu alaikum", "ہیلو|السلام علیکم", "hello|salam", "مرحبا", "नमस्ते|हेलो", "namaste|hello", "hola", "bonjour", "hallo", "你好", "こんにちは", "merhaba", "olá", "안녕하세요", "ciao", "привет"),
        row("how are you", "কেমন আছেন?", "kemon achen?", "آپ کیسے ہیں؟", "aap kaise hain?", "كيف حالك؟", "आप कैसे हैं?", "aap kaise hain?", "¿cómo estás?", "comment allez-vous?", "wie geht es dir?", "你好吗？", "お元気ですか？", "nasılsın?", "como você está?", "어떻게 지내세요?", "come stai?", "как дела?"),
        row("i am fine", "আমি ভালো আছি", "ami bhalo achi", "میں ٹھیک ہوں", "main theek hoon", "أنا بخير", "मैं ठीक हूँ", "main theek hoon", "estoy bien", "je vais bien", "mir geht es gut", "我很好", "元気です", "iyiyim", "estou bem", "잘 지내요", "sto bene", "у меня всё хорошо"),
        row("good morning", "শুভ সকাল", "shubho shokal", "صبح بخیر", "subah bakhair", "صباح الخير", "सुप्रभात", "suprabhat", "buenos días", "bonjour", "guten Morgen", "早上好", "おはようございます", "günaydın", "bom dia", "좋은 아침", "buongiorno", "доброе утро"),
        row("good night", "শুভ রাত্রি", "shubho ratri", "شب بخیر", "shab bakhair", "تصبح على خير", "शुभ रात्रि", "shubh ratri", "buenas noches", "bonne nuit", "gute Nacht", "晚安", "おやすみなさい", "iyi geceler", "boa noite", "안녕히 주무세요", "buonanotte", "спокойной ночи"),
        row("thank you", "ধন্যবাদ", "dhonnobad", "شکریہ", "shukriya", "شكرا", "धन्यवाद", "dhanyavaad", "gracias", "merci", "danke", "谢谢", "ありがとう", "teşekkürler", "obrigado", "감사합니다", "grazie", "спасибо"),
        row("sorry", "দুঃখিত", "dukkhito", "معاف کیجیے", "maaf kijiye", "آسف", "माफ़ करें", "maaf karen", "lo siento", "désolé", "entschuldigung", "对不起", "すみません", "üzgünüm", "desculpe", "죄송합니다", "mi dispiace", "извините"),
        row("please", "দয়া করে", "doya kore", "براہ کرم", "meherbani", "من فضلك", "कृपया", "kripya", "por favor", "s'il vous plaît", "bitte", "请", "お願いします", "lütfen", "por favor", "부탁합니다", "per favore", "пожалуйста"),
        row("yes", "হ্যাঁ|জি", "haan|ji", "ہاں|جی", "haan|ji", "نعم", "हाँ", "haan", "sí", "oui", "ja", "是", "はい", "evet", "sim", "네", "sì", "да"),
        row("no", "না", "na", "نہیں", "nahi", "لا", "नहीं", "nahi", "no", "non", "nein", "不", "いいえ", "hayır", "não", "아니요", "no", "нет"),
        row("okay", "ঠিক আছে", "thik ache", "ٹھیک ہے", "theek hai", "حسنا", "ठीक है", "theek hai", "vale", "d'accord", "okay", "好的", "わかりました", "tamam", "tudo bem", "알겠습니다", "va bene", "хорошо"),
        row("can you hear me", "আপনি কি আমাকে শুনতে পাচ্ছেন?", "apni ki amake shunte pacchen?", "کیا آپ مجھے سن سکتے ہیں؟", "kya aap mujhe sun sakte hain?", "هل تسمعني؟", "क्या आप मुझे सुन सकते हैं?", "kya aap mujhe sun sakte hain?", "¿me escuchas?", "m'entendez-vous?", "hörst du mich?", "你能听到我吗？", "聞こえますか？", "beni duyuyor musun?", "você está me ouvindo?", "제 목소리 들리세요?", "mi senti?", "ты меня слышишь?"),
        row("i cannot hear you", "আমি আপনাকে শুনতে পাচ্ছি না", "ami apnake shunte pacchi na", "مجھے آپ کی آواز نہیں آ رہی", "awaz nahi aa rahi", "لا أستطيع سماعك", "मुझे आपकी आवाज़ नहीं आ रही", "mujhe awaz nahi aa rahi", "no te escucho", "je ne vous entends pas", "ich höre dich nicht", "我听不见你说话", "聞こえません", "seni duyamıyorum", "não estou te ouvindo", "잘 안 들려요", "non ti sento", "я тебя не слышу"),
        row("speak slowly", "ধীরে বলুন", "dhire bolun", "آہستہ بولیں", "ahista bolein", "تحدث ببطء", "धीरे बोलिए", "dheere boliye", "habla más lento", "parlez lentement", "sprich langsam", "请说慢一点", "ゆっくり話してください", "yavaş konuş", "fale devagar", "천천히 말씀해 주세요", "parla più lentamente", "говорите медленнее"),
        row("please repeat", "আবার বলুন", "abar bolun", "دوبارہ کہیں", "dobara kahein", "أعد من فضلك", "कृपया दोहराएं", "dobara boliye", "repite por favor", "répétez s'il vous plaît", "bitte wiederholen", "请再说一遍", "もう一度お願いします", "tekrar eder misiniz", "repita por favor", "다시 말씀해 주세요", "ripeti per favore", "повторите пожалуйста"),
        row("i understand", "আমি বুঝতে পেরেছি", "ami bujhte perechi", "میں سمجھ گیا", "samajh gaya", "فهمت", "मैं समझ गया", "main samajh gaya", "entiendo", "je comprends", "ich verstehe", "我明白了", "わかりました", "anladım", "eu entendi", "이해했어요", "ho capito", "я понял"),
        row("i do not understand", "আমি বুঝতে পারছি না", "ami bujhte parchi na", "میں سمجھا نہیں", "samjha nahi", "لا أفهم", "मैं नहीं समझा", "nahi samjha", "no entiendo", "je ne comprends pas", "ich verstehe nicht", "我听不懂", "わかりません", "anlamadım", "não entendi", "이해하지 못했어요", "non capisco", "я не понимаю"),
        row("wait a minute", "এক মিনিট অপেক্ষা করুন", "ek minute opekka koroon", "ایک منٹ انتظار کریں", "ek minute ruko", "انتظر دقيقة", "एक मिनट रुकिए", "ek minute rukiye", "espera un minuto", "attendez une minute", "warte eine Minute", "等一下", "ちょっと待ってください", "bir dakika bekle", "espere um minuto", "잠깐만 기다려 주세요", "aspetta un minuto", "подождите минуту"),
        row("call me back", "আমাকে পরে কল করবেন", "amake pore call korben", "مجھے واپس کال کریں", "wapas call karein", "أعد الاتصال بي", "मुझे वापस कॉल करें", "wapas call karen", "llámame luego", "rappelez-moi", "ruf mich zurück", "请给我回电话", "折り返しお電話ください", "beni geri ara", "me ligue de volta", "다시 전화해 주세요", "richiamami", "перезвони мне"),
        row("i am coming", "আমি আসছি", "ami ashchi", "میں آ رہا ہوں", "main aa raha hoon", "أنا قادم", "मैं आ रहा हूँ", "main aa raha hoon", "ya voy", "j'arrive", "ich komme", "我来了", "今向かっています", "geliyorum", "estou indo", "가고 있어요", "sto arrivando", "я иду"),
        row("going", "যাচ্ছি", "jacchi", "جا رہا ہوں", "ja raha hoon", "ذاهب", "जा रहा हूँ", "ja raha hoon", "yendo", "vais", "gehe", "去", "行く", "gidiyorum", "indo", "가는 중", "andando", "иду"),
        row("home", "বাসায়|বাড়ি", "bashay|bari", "گھر", "ghar", "البيت", "घर", "ghar", "casa", "maison", "Zuhause", "家", "家", "ev", "casa", "집", "casa", "дом"),
        row("work", "কাজ|অফিস", "kaj|office", "کام", "kaam", "عمل", "काम", "kaam", "trabajo", "travail", "Arbeit", "工作", "仕事", "iş", "trabalho", "일", "lavoro", "работа"),
        row("hospital", "হাসপাতাল", "hashpatal", "ہسپتال", "aspatal", "مستشفى", "अस्पताल", "aspatal", "hospital", "hôpital", "Krankenhaus", "医院", "病院", "hastane", "hospital", "병원", "ospedale", "больница"),
        row("doctor", "ডাক্তার", "daktar", "ڈاکٹر", "doctor", "طبيب", "डॉक्टर", "doctor", "médico", "médecin", "Arzt", "医生", "医者", "doktor", "médico", "의사", "medico", "врач"),
        row("help", "সাহায্য", "shahajjo", "مدد", "madad", "مساعدة", "मदद", "madad", "ayuda", "aide", "Hilfe", "帮助", "助け", "yardım", "ajuda", "도움", "aiuto", "помощь"),
        row("water", "পানি|জল", "pani|jol", "پانی", "paani", "ماء", "पानी", "paani", "agua", "eau", "Wasser", "水", "水", "su", "água", "물", "acqua", "вода"),
        row("food", "খাবার", "khabar", "کھانا", "khana", "طعام", "खाना", "khana", "comida", "nourriture", "Essen", "食物", "食べ物", "yemek", "comida", "음식", "cibo", "еда"),
        row("money", "টাকা", "taka", "پیسے", "paise", "مال", "पैसे", "paise", "dinero", "argent", "Geld", "钱", "お金", "para", "dinheiro", "돈", "soldi", "деньги"),
        row("time", "সময়", "shomoy", "وقت", "waqt", "وقت", "समय", "samay", "tiempo|hora", "temps", "Zeit", "时间", "時間", "zaman", "tempo", "시간", "tempo", "время"),
        row("friend", "বন্ধু", "bondhu", "دوست", "dost", "صديق", "दोस्त", "dost", "amigo", "ami", "Freund", "朋友", "友達", "arkadaş", "amigo", "친구", "amico", "друг"),
        row("family", "পরিবার", "poribar", "خاندان", "khandan", "عائلة", "परिवार", "parivar", "familia", "famille", "Familie", "家庭", "家族", "aile", "família", "가족", "famiglia", "семья"),
        row("mother", "মা|আম্মু", "ma|ammu", "ماں|امی", "maa|ammi", "أم", "माँ", "maa", "madre", "mère", "Mutter", "妈妈", "母", "anne", "mãe", "어머니", "madre", "мама"),
        row("father", "বাবা|আব্বু", "baba|abbu", "والد|ابو", "walid|abbu", "أب", "पिता", "pita", "padre", "père", "Vater", "爸爸", "父", "baba", "pai", "아버지", "padre", "папа"),
        row("good", "ভালো", "bhalo", "اچھا", "accha", "جيد", "अच्छा", "accha", "bueno", "bon", "gut", "好", "良い", "iyi", "bom", "좋은", "buono", "хорошо"),
        row("need", "দরকার|প্রয়োজন", "dorkar|proyojon", "ضرورت", "zaroorat", "أحتاج", "ज़रूरत", "zaroorat", "necesitar", "besoin", "brauchen", "需要", "必要", "ihtiyaç", "precisar", "필요하다", "bisogno", "нужно"),
        row("want", "চাই", "chai", "چاہتا ہوں", "chahta hoon", "أريد", "चाहता हूँ", "chahta hoon", "quiero", "veux", "will", "想要", "欲しい", "istiyorum", "quero", "원한다", "voglio", "хочу"),
        row("know", "জানি", "jani", "جانتا ہوں", "janta hoon", "أعرف", "जानता हूँ", "janta hoon", "sé", "sais", "weiß", "知道", "知っている", "biliyorum", "sei", "안다", "so", "знаю"),
        row("come", "আসুন|এসো", "ashun|esho", "آئیں", "aayein", "تعال", "आइए", "aaiye", "ven", "viens", "komm", "来", "来て", "gel", "venha", "오세요", "vieni", "приходи"),
        row("go", "যান|যাও", "jan|jao", "جائیں", "jayein", "اذهب", "जाइए", "jaiye", "ve", "allez", "geh", "去", "行って", "git", "vá", "가세요", "vai", "иди"),
        row("send", "পাঠান", "pathan", "بھیجیں", "bhejein", "أرسل", "भेजें", "bhejen", "enviar", "envoyer", "senden", "发送", "送る", "gönder", "enviar", "보내다", "invia", "отправить"),
        row("message", "মেসেজ|বার্তা", "message|barta", "پیغام", "paigham", "رسالة", "संदेश", "sandesh", "mensaje", "message", "Nachricht", "消息", "メッセージ", "mesaj", "mensagem", "메시지", "messaggio", "сообщение"),
        row("location", "ঠিকানা|লোকেশন", "thikana|location", "مقام|لوکیشن", "jagah", "موقع", "स्थान|लोकेशन", "sthan", "ubicación", "lieu", "Standort", "位置", "場所", "konum", "localização", "위치", "posizione", "местоположение"),
        row("number", "নম্বর", "nombor", "نمبر", "number", "رقم", "नंबर", "number", "número", "numéro", "Nummer", "号码", "番号", "numara", "número", "번호", "numero", "номер"),
        row("name", "নাম", "nam", "نام", "naam", "اسم", "नाम", "naam", "nombre", "nom", "Name", "名字", "名前", "isim", "nome", "이름", "nome", "имя"),
        row("and", "এবং|আর", "ebong|ar", "اور", "aur", "و", "और", "aur", "y", "et", "und", "和", "と", "ve", "e", "그리고", "e", "и"),
        row("but", "কিন্তু", "kintu", "لیکن", "lekin", "لكن", "लेकिन", "lekin", "pero", "mais", "aber", "但是", "でも", "ama", "mas", "하지만", "ma", "но"),
        row("with", "সাথে", "shathe", "ساتھ", "saath", "مع", "साथ", "saath", "con", "avec", "mit", "和", "と", "ile", "com", "함께", "con", "с"),
        row("for", "জন্য", "jonno", "کے لیے", "ke liye", "لـ", "के लिए", "ke liye", "para", "pour", "für", "为了", "ために", "için", "para", "위해", "per", "для"),
        row("in", "ভিতরে|মধ্যে", "moddhe", "میں", "mein", "في", "में", "mein", "en", "dans", "in", "在", "中に", "içinde", "em", "안에", "in", "в"),
        row("from", "থেকে", "theke", "سے", "se", "من", "से", "se", "de", "de", "von", "从", "から", "dan", "de", "부터", "da", "от"),
        row("to", "দিকে|কে", "dike", "کو", "ko", "إلى", "को", "ko", "a", "à", "zu", "到", "へ", "e", "para", "에게", "a", "к"),
        row("at", "এ|তে", "e", "پر", "par", "في", "पर", "par", "en", "à", "bei", "在", "で", "de", "em", "에서", "a", "в"),
        row("zero", "শূন্য", "shunno", "صفر", "sifar", "صفر", "शून्य", "shunya", "cero", "zéro", "null", "零", "ゼロ", "sıfır", "zero", "영", "zero", "ноль"),
        row("one", "এক", "ek", "ایک", "ek", "واحد", "एक", "ek", "uno", "un", "eins", "一", "一", "bir", "um", "하나", "uno", "один"),
        row("two", "দুই", "dui", "دو", "do", "اثنان", "दो", "do", "dos", "deux", "zwei", "二", "二", "iki", "dois", "둘", "due", "два"),
        row("three", "তিন", "tin", "تین", "teen", "ثلاثة", "तीन", "teen", "tres", "trois", "drei", "三", "三", "üç", "três", "셋", "tre", "три"),
        row("four", "চার", "char", "چار", "char", "أربعة", "चार", "char", "cuatro", "quatre", "vier", "四", "四", "dört", "quatro", "넷", "quattro", "четыре"),
        row("five", "পাঁচ", "pach", "پانچ", "paanch", "خمسة", "पाँच", "paanch", "cinco", "cinq", "fünf", "五", "五", "beş", "cinco", "다섯", "cinque", "пять"),
        row("ten", "দশ", "dosh", "دس", "das", "عشرة", "दस", "das", "diez", "dix", "zehn", "十", "十", "on", "dez", "열", "dieci", "десять"),
        row("on the way", "আমি পথে আছি", "ami pothe achi", "میں راستے میں ہوں", "main raste mein hoon", "أنا في الطريق", "मैं रास्ते में हूँ", "main raste mein hoon", "en camino", "en route", "unterwegs", "在路上", "向かっています", "yoldayım", "a caminho", "가는 중이에요", "sto arrivando", "в пути"),
        row("i have arrived", "আমি পৌঁছে গেছি", "ami pouchhe gechi", "میں پہنچ گیا ہوں", "main pahunch gaya hoon", "لقد وصلت", "मैं पहुँच गया हूँ", "main pahunch gaya hoon", "he llegado", "je suis arrivé", "ich bin angekommen", "我到了", "到着しました", "geldim", "cheguei", "도착했어요", "sono arrivato", "я приехал"),
        row("busy right now", "আমি এখন ব্যস্ত", "ami ekhon byasto", "میں ابھی مصروف ہوں", "main abhi masroof hoon", "أنا مشغول الآن", "मैं अभी व्यस्त हूँ", "main abhi vyast hoon", "ocupado ahora mismo", "occupé pour le moment", "gerade beschäftigt", "我现在很忙", "今忙しいです", "şu an meşgulüm", "ocupado agora", "지금 바빠요", "occupato adesso", "сейчас занят"),
        row("who is speaking", "কে বলছেন?", "ke bolchen?", "کون بول رہا ہے؟", "kaun bol raha hai?", "من يتحدث؟", "कौन बोल रहा है?", "kaun bol raha hai?", "¿quién habla?", "qui parle?", "wer spricht?", "请问哪位？", "どちら様ですか？", "kim konuşuyor?", "quem está falando?", "누구세요?", "chi parla?", "кто говорит?"),
        row("wrong number", "ভুল নম্বর", "bhul nombor", "غلط نمبر", "ghalat number", "رقم خاطئ", "गलत नंबर", "galat number", "número equivocado", "mauvais numéro", "falsche Nummer", "打错了", "間違い電話です", "yanlış numara", "número errado", "잘못 거셨습니다", "numero sbagliato", "неправильный номер"),
        row("talk to you soon", "পরে কথা হবে", "pore kotha hobe", "جلد بات ہوگی", "jald baat hogi", "أتحدث معك قريبا", "जल्द बात होगी", "jald baat hogi", "hablamos pronto", "à bientôt", "bis bald", "回头聊", "また後で話しましょう", "yakında görüşürüz", "falamos em breve", "곧 다시 이야기해요", "a presto", "скоро поговорим"),
        row("no problem", "কোনো সমস্যা নেই", "kono shomossha nei", "کوئی مسئلہ نہیں", "koi masla nahi", "لا مشكلة", "कोई बात नहीं", "koi baat nahi", "no hay problema", "pas de problème", "kein Problem", "没问题", "問題ありません", "sorun değil", "sem problema", "문제없어요", "nessun problema", "без проблем"),
        row("excuse me", "মাফ করবেন", "maaf korben", "معاف کیجیے", "maaf kijiye", "عفوا", "माफ़ कीजिए", "maaf kijiye", "disculpa", "excusez-moi", "entschuldigung", "打扰一下", "すみません", "affedersiniz", "com licença", "실례합니다", "mi scusi", "извините"),
        row("good afternoon", "শুভ অপরাহ্ণ", "shubho oporahno", "سہ پہر بخیر", "sahpahar bakhair", "مساء الخير", "नमस्कार", "namaskar", "buenas tardes", "bon après-midi", "guten Tag", "下午好", "こんにちは", "tünaydın", "boa tarde", "안녕하세요", "buon pomeriggio", "добрый день"),
        row("good evening", "শুভ সন্ধ্যা", "shubho shondha", "شام بخیر", "shaam bakhair", "مساء الخير", "शुभ संध्या", "shubh sandhya", "buenas noches", "bonsoir", "guten Abend", "晚上好", "こんばんは", "iyi akşamlar", "boa noite", "안녕하세요", "buonasera", "добрый вечер"),
        row("have a nice day", "আপনার দিনটি শুভ হোক", "apnar dinti shubho hok", "آپ کا دن اچھا گزرے", "aapka din accha guzre", "أتمنى لك يوما سعيدا", "आपका दिन शुभ हो", "aapka din shubh ho", "que tengas un buen día", "bonne journée", "schönen Tag noch", "祝你今天愉快", "良い一日を", "iyi günler", "tenha um bom dia", "좋은 하루 보내세요", "buona giornata", "хорошего дня"),
        row("in a meeting", "আমি মিটিংয়ে আছি", "ami meeting e achi", "میں میٹنگ میں ہوں", "main meeting mein hoon", "أنا في اجتماع", "मैं मीटिंग में हूँ", "main meeting mein hoon", "en una reunión", "en réunion", "in einer Besprechung", "我在开会", "会議中です", "toplantıdayım", "em uma reunião", "회의 중이에요", "in riunione", "на совещании"),
        row("at the gate", "আমি গেটের সামনে আছি", "ami gate er shamne achi", "میں گیٹ پر ہوں", "main gate par hoon", "عند البوابة", "मैं गेट पर हूँ", "main gate par hoon", "en la puerta", "à l'entrée", "am Tor", "在门口", "ゲートにいます", "kapıdayım", "no portão", "정문에 있어요", "al cancello", "у ворот"),
        row("open the door", "দরজা খুলুন", "dorja khulun", "دروازہ کھولیں", "darwaza kholein", "افتح الباب", "दरवाज़ा खोलिए", "darwaza kholiye", "abre la puerta", "ouvrez la porte", "öffne die Tür", "请开门", "ドアを開けてください", "kapıyı aç", "abra a porta", "문 열어주세요", "apri la porta", "откройте дверь"),
        row("send me the location", "আমাকে লোকেশন পাঠান", "amake location pathan", "مجھے لوکیشن بھیجیں", "mujhe location bhejein", "أرسل لي الموقع", "मुझे लोकेशन भेजिए", "mujhe location bhejiye", "envíame la ubicación", "envoyez-moi votre position", "schick mir den Standort", "把位置发给我", "位置情報を送ってください", "bana konum gönder", "me envie a localização", "위치를 보내주세요", "mandami la posizione", "отправь мне геолокацию"),
        row("network is weak", "নেটওয়ার্ক দুর্বল", "network durbol", "نیٹ ورک کمزور ہے", "network kamzor hai", "الشبكة ضعيفة", "नेटवर्क कमज़ोर है", "network kamzor hai", "la señal es débil", "le réseau est faible", "schlechtes Netz", "信号不好", "電波が弱いです", "şebeke zayıf", "sinal fraco", "신호가 약해요", "segnale debole", "слабый сигнал"),
        row("phone battery is low", "ফোনের চার্জ শেষ হয়ে আসছে", "phone er charge kom", "فون کی بیٹری کم ہے", "phone ki battery kam hai", "بطارية الهاتف منخفضة", "फ़ोन की बैटरी कम है", "phone ki battery kam hai", "batería baja", "batterie faible", "Akku schwach", "手机快没电了", "充電が少ないです", "şarjım az", "bateria fraca", "배터리가 부족해요", "batteria scarica", "телефон разряжается"),
        row("how much does it cost", "এটার দাম কত?", "etar dam koto?", "اس کی قیمت کیا ہے؟", "is ki qeemat kya hai?", "كم يكلف هذا؟", "इसकी कीमत कितनी है?", "iski keemat kitni hai?", "¿cuánto cuesta?", "combien ça coûte?", "wie viel kostet das?", "这个多少钱？", "いくらですか？", "ne kadar?", "quanto custa?", "얼마예요?", "quanto costa?", "сколько это стоит?"),
        row("order is ready", "অর্ডার তৈরি", "order toiri", "آرڈر تیار ہے", "order tayyar hai", "الطلب جاهز", "ऑर्डर तैयार है", "order taiyar hai", "el pedido está listo", "la commande est prête", "Bestellung ist fertig", "订单准备好了", "注文の準備ができました", "sipariş hazır", "pedido pronto", "주문 준비되었습니다", "ordine pronto", "заказ готов"),
        row("i am late", "আমার দেরি হয়ে গেছে", "amar deri hoye geche", "مجھے دیر ہو گئی ہے", "mujhe der ho gayi hai", "أنا متأخر", "मुझे देर हो गई है", "mujhe der ho gayi hai", "llego tarde", "je suis en retard", "ich verspäte mich", "我迟到了", "遅れています", "geç kaldım", "estou atrasado", "늦었어요", "sono in ritardo", "я опоздал"),
        row("stay on the line", "লাইনে থাকুন", "line e thakun", "لائن پر رہیں", "line par rahein", "ابق على الخط", "लाइन पर बने रहें", "line par bane rahen", "no cuelgues", "restez en ligne", "bleiben Sie dran", "请不要挂断", "そのままお待ちください", "hatta kalın", "aguarde na linha", "끊지 말고 기다려 주세요", "rimani in linea", "оставайтесь на линии"),
        row("welcome", "স্বাগতম", "shagotom", "خوش آمدید", "khush aamdeed", "أهلا وسهلا", "स्वागत है", "swagat hai", "bienvenido", "bienvenue", "willkommen", "欢迎", "ようこそ", "hoş geldiniz", "bem-vindo", "환영합니다", "benvenuto", "добро пожаловать"),
        row("are you free", "আপনি কি ফ্রি আছেন?", "apni ki free achen?", "کیا آپ فارغ ہیں؟", "kya aap farigh hain?", "هل أنت متفرغ؟", "क्या आप खाली हैं?", "kya aap free hain?", "¿estás libre?", "êtes-vous libre?", "hast du Zeit?", "你有空吗？", "今お時間ありますか？", "müsait misin?", "você está livre?", "지금 시간 되세요?", "sei libero?", "ты свободен?")
    )

    private fun row(
        en: String, bn: String, bnLatn: String, ur: String, urLatn: String,
        ar: String, hi: String, hiLatn: String, es: String, fr: String,
        de: String, zh: String, ja: String, tr: String, pt: String,
        ko: String, it: String, ru: String
    ): Map<String, String> = mapOf(
        "en" to en, "bn" to bn, "bn_latn" to bnLatn, "ur" to ur, "ur_latn" to urLatn,
        "ar" to ar, "hi" to hi, "hi_latn" to hiLatn, "es" to es, "fr" to fr,
        "de" to de, "zh" to zh, "ja" to ja, "tr" to tr, "pt" to pt,
        "ko" to ko, "it" to it, "ru" to ru
    )

    private fun ensureSeededInMemory() {
        if (dictionaryMaps.isNotEmpty()) return
        synchronized(this) {
            if (dictionaryMaps.isNotEmpty()) return
            for (code in langCodes) {
                dictionaryMaps[code] = HashMap()
            }
            for (r in builtInMegaCorpus) {
                indexRowIntoMaps(r, dictionaryMaps)
            }
            entryCount = builtInMegaCorpus.size
        }
    }

    private fun indexRowIntoMaps(
        rowMap: Map<String, String>,
        maps: MutableMap<String, MutableMap<String, Map<String, String>>>
    ) {
        for ((code, text) in rowMap) {
            if (text.isBlank()) continue
            val langMap = maps[code] ?: continue
            val variants = text.split('|')
            for (rawVariant in variants) {
                val variant = normalizeLookupKey(rawVariant)
                if (variant.isNotEmpty()) {
                    langMap.putIfAbsent(variant, rowMap)
                }
            }
        }
    }

    suspend fun warmUp(context: Context) {
        appFilesDir = context.filesDir
        if (isWarmedUp) return
        withContext(Dispatchers.IO) {
            try {
                val maps = HashMap<String, MutableMap<String, Map<String, String>>>(langCodes.size)
                for (code in langCodes) {
                    maps[code] = HashMap()
                }
                for (r in builtInMegaCorpus) {
                    indexRowIntoMaps(r, maps)
                }

                var assetCount = 0
                runCatching {
                    context.assets.open("big_dictionary.tsv").bufferedReader().useLines { lineSeq ->
                        val iterator = lineSeq.iterator()
                        if (!iterator.hasNext()) return@useLines
                        val headerParts = iterator.next().split('\t').map { it.trim().lowercase() }
                        val codeToIndex = HashMap<String, Int>(headerParts.size)
                        headerParts.forEachIndexed { idx, code -> codeToIndex[code] = idx }

                        while (iterator.hasNext()) {
                            val line = iterator.next()
                            if (line.isBlank()) continue
                            val cols = line.split('\t')
                            if (cols.size < 2) continue

                            val rowMap = HashMap<String, String>(cols.size)
                            for ((code, colIdx) in codeToIndex) {
                                if (colIdx < cols.size) {
                                    rowMap[code] = cols[colIdx].trim()
                                }
                            }
                            indexRowIntoMaps(rowMap, maps)
                            assetCount++
                        }
                    }
                }

                loadLearnedMemoryFromDisk(context.filesDir)

                synchronized(this@OfflineDictionaryTranslator) {
                    dictionaryMaps.clear()
                    dictionaryMaps.putAll(maps)
                    entryCount = assetCount + builtInMegaCorpus.size
                    isWarmedUp = true
                }
                Log.d(TAG, "Mega-Brain ready: $entryCount corpus entries + ${learnedMemory.size} learned phrases")
            } catch (e: Exception) {
                Log.e(TAG, "Mega-Brain warmUp fell back to built-in corpus", e)
                ensureSeededInMemory()
            }
        }
    }

    fun getEntryCount(): Int {
        val learnedCount = synchronized(learnedLock) { learnedMemory.size }
        return entryCount + learnedCount
    }

    fun getLearnedMemoryCount(): Int = synchronized(learnedLock) { learnedMemory.size }

    fun lookupLearnedExact(
        sourceText: String,
        sourceLangName: String,
        targetLangName: String
    ): String? {
        val srcCode = langNameToCode[sourceLangName.lowercase().trim()] ?: return null
        val tgtCode = langNameToCode[targetLangName.lowercase().trim()] ?: return null
        if (srcCode == tgtCode) return null
        val norm = normalizeLookupKey(expandEnglishContractions(sourceText))
        if (norm.isBlank()) return null
        return synchronized(learnedLock) {
            learnedMemory[memoryKey(srcCode, tgtCode, norm)]
        }
    }

    fun learnPhrase(
        sourceLangName: String,
        sourceText: String,
        targetLangName: String,
        translatedText: String
    ) {
        val srcCode = langNameToCode[sourceLangName.lowercase().trim()] ?: return
        val tgtCode = langNameToCode[targetLangName.lowercase().trim()] ?: return
        if (srcCode == tgtCode) return
        val srcNorm = normalizeLookupKey(expandEnglishContractions(sourceText))
        val tgtClean = translatedText.trim()
        if (srcNorm.isBlank() || tgtClean.isBlank() || srcNorm.length > 260) return

        val forwardKey = memoryKey(srcCode, tgtCode, srcNorm)
        val reverseNorm = normalizeLookupKey(tgtClean)
        val reverseKey = if (reverseNorm.isNotBlank() && reverseNorm.length <= 260) {
            memoryKey(tgtCode, srcCode, reverseNorm)
        } else {
            null
        }
        val changed = synchronized(learnedLock) {
            val prev = learnedMemory[forwardKey]
            learnedMemory[forwardKey] = tgtClean
            if (reverseKey != null && !learnedMemory.containsKey(reverseKey)) {
                learnedMemory[reverseKey] = sourceText.trim()
            }
            prev != tgtClean
        }

        if (changed) {
            scheduleDebouncedPersist()
        }
    }

    private fun scheduleDebouncedPersist() {
        if (appFilesDir == null) return
        persistJob?.cancel()
        persistJob = memoryScope.launch {
            delay(450L)
            persistLearnedMemoryNow()
        }
    }

    private fun memoryKey(src: String, tgt: String, normText: String): String = "$src|$tgt|$normText"

    private fun loadLearnedMemoryFromDisk(filesDir: File) {
        val file = File(filesDir, MEMORY_FILE_NAME)
        if (!file.exists()) return
        runCatching {
            val loaded = ArrayList<Pair<String, String>>(512)
            file.forEachLine { line ->
                val parts = line.split('\t')
                if (parts.size == 4) {
                    loaded.add(memoryKey(parts[0], parts[1], parts[2]) to parts[3])
                }
            }
            synchronized(learnedLock) {
                for ((k, v) in loaded) {
                    learnedMemory[k] = v
                }
            }
        }
    }

    private fun persistLearnedMemoryNow() {
        val dir = appFilesDir ?: return
        synchronized(persistLock) {
            runCatching {
                val tmp = File(dir, MEMORY_TMP_FILE_NAME)
                val target = File(dir, MEMORY_FILE_NAME)
                val entries = synchronized(learnedLock) {
                    learnedMemory.entries.map { it.key to it.value }
                }.takeLast(MAX_LEARNED_ENTRIES)
                tmp.bufferedWriter().use { writer ->
                    for ((k, v) in entries) {
                        val kp = k.split('|', limit = 3)
                        if (kp.size == 3) {
                            val safeVal = v.replace('\t', ' ').replace('\n', ' ')
                            writer.write("${kp[0]}\t${kp[1]}\t${kp[2]}\t$safeVal\n")
                        }
                    }
                }
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
            }
        }
    }

    fun detectLanguage(text: String): String {
        ensureSeededInMemory()
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return "en"
        val sample = trimmed.take(100)

        var bengaliChars = 0
        var arabicChars = 0
        var devanagariChars = 0
        var cjkChars = 0
        var kanaChars = 0
        var hangulChars = 0
        var cyrillicChars = 0

        for (ch in sample) {
            val code = ch.code
            when {
                code in 0x0980..0x09FF -> bengaliChars++
                code in 0x0600..0x06FF || code in 0x0750..0x077F -> arabicChars++
                code in 0x0900..0x097F -> devanagariChars++
                code in 0x4E00..0x9FFF -> cjkChars++
                code in 0x3040..0x30FF -> kanaChars++
                code in 0xAC00..0xD7AF -> hangulChars++
                code in 0x0400..0x04FF -> cyrillicChars++
            }
        }

        when {
            bengaliChars > 0 -> return "bn"
            arabicChars > 0 -> {
                val hasUrduSpecific = sample.any { it in "\u0679\u0688\u0691\u06BA\u06BE\u06C1\u06D2\u067E\u0686\u06AF\u06CC" }
                return if (hasUrduSpecific) "ur" else "ar"
            }
            devanagariChars > 0 -> return "hi"
            kanaChars > 0 -> return "ja"
            hangulChars > 0 -> return "ko"
            cjkChars > 0 -> return "zh"
            cyrillicChars > 0 -> return "ru"
        }

        val norm = normalizeLookupKey(sample)
        val tokens = norm.split(' ').filter { it.isNotBlank() }

        for (code in listOf("bn_latn", "ur_latn", "hi_latn", "es", "fr", "de", "pt", "it", "tr")) {
            if (dictionaryMaps[code]?.containsKey(norm) == true) return code
        }

        val bnLatnHints = setOf("ami", "tumi", "apni", "kemon", "acho", "achen", "bhalo", "kothay", "korbo", "korchi", "dhonnobad", "thik", "ache", "ammu", "abbu", "amar", "apnar", "bolun", "shunte")
        val hiUrHints = setOf("aap", "main", "hum", "kaise", "kahan", "theek", "hoon", "shukriya", "dhanyavaad", "kya", "haal", "hai", "hain", "nahi", "bhai", "kripya", "batao", "samajh")
        val esHints = setOf("hola", "gracias", "como", "estas", "estoy", "buenos", "buenas", "donde", "por", "favor", "llamada", "tengo")
        val frHints = setOf("bonjour", "merci", "comment", "allez", "vous", "je", "suis", "bien", "pourquoi", "avec", "oui")
        val deHints = setOf("hallo", "danke", "wie", "geht", "ich", "bin", "gut", "bitte", "warum", "nicht")
        val trHints = setOf("merhaba", "tesekkurler", "teşekkürler", "nasilsin", "nasılsın", "iyiyim", "evet", "hayir", "hayır", "lutfen", "lütfen")

        var bnScore = 0
        var hiScore = 0
        var esScore = 0
        var frScore = 0
        var deScore = 0
        var trScore = 0
        for (t in tokens) {
            if (t in bnLatnHints) bnScore++
            if (t in hiUrHints) hiScore++
            if (t in esHints) esScore++
            if (t in frHints) frScore++
            if (t in deHints) deScore++
            if (t in trHints) trScore++
        }

        val maxScore = maxOf(bnScore, hiScore, esScore, frScore, deScore, trScore)
        if (maxScore > 0) {
            return when (maxScore) {
                bnScore -> "bn_latn"
                hiScore -> "hi_latn"
                esScore -> "es"
                frScore -> "fr"
                deScore -> "de"
                trScore -> "tr"
                else -> "en"
            }
        }
        return "en"
    }

    fun translate(utterance: String, sourceLangName: String, targetLangName: String): String {
        ensureSeededInMemory()
        val trimmed = utterance.trim()
        if (trimmed.isEmpty()) return ""

        val srcCode = langNameToCode[sourceLangName.lowercase().trim()] ?: "en"
        val tgtCode = langNameToCode[targetLangName.lowercase().trim()] ?: "en"
        if (srcCode == tgtCode) return trimmed

        return translateByCodes(trimmed, srcCode, tgtCode)
    }

    fun detectAndTranslateAuto(
        utterance: String,
        otherPersonLangName: String,
        myLangName: String
    ): Pair<Boolean, String> {
        ensureSeededInMemory()
        val trimmed = utterance.trim()
        if (trimmed.isEmpty()) return true to ""

        val otherBase = langNameToCode[otherPersonLangName.lowercase().trim()] ?: "en"
        val myBase = langNameToCode[myLangName.lowercase().trim()] ?: "bn"

        val detected = detectLanguage(trimmed)
        val detectedBase = detected.substringBefore('_')
        val isFromOther = when {
            detectedBase == otherBase -> true
            detectedBase == myBase -> false
            else -> true
        }

        val srcCode = if (isFromOther) {
            if (detected.startsWith(otherBase)) detected else otherBase
        } else {
            if (detected.startsWith(myBase)) detected else myBase
        }
        val tgtCode = if (isFromOther) myBase else otherBase

        return isFromOther to translateByCodes(trimmed, srcCode, tgtCode)
    }

    private fun getLearned(srcCode: String, tgtCode: String, normKey: String): String? {
        return synchronized(learnedLock) {
            learnedMemory[memoryKey(srcCode, tgtCode, normKey)]
        }
    }

    private fun translateByCodes(rawText: String, srcCode: String, tgtCode: String): String {
        val expanded = expandEnglishContractions(rawText)
        val norm = normalizeLookupKey(expanded)
        if (norm.isEmpty()) return rawText

        // 1. Whole-utterance AI translation memory hit (exact)
        getLearned(srcCode, tgtCode, norm)?.let { return it }
        val baseSrc = srcCode.substringBefore('_')
        if (baseSrc != srcCode) {
            getLearned(baseSrc, tgtCode, norm)?.let { return it }
        }

        // 2. Multi-clause decomposition for natural spoken sentences ("Hello, how are you? I am on the way.")
        val clauses = rawText.split(Regex("(?<=[.?!।؟？！。])\\s+|\\s*[,;،؛]+\\s*"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (clauses.size > 1) {
            val translatedClauses = clauses.map { clause ->
                translateSingleClause(clause, srcCode, tgtCode)
            }
            return translatedClauses.joinToString(" ")
        }

        return translateSingleClause(rawText, srcCode, tgtCode)
    }

    private fun translateSingleClause(rawText: String, srcCode: String, tgtCode: String): String {
        val trailingPunct = rawText.lastOrNull()?.let { ch ->
            when (ch) {
                '?', '؟', '？' -> '?'
                '!', '！' -> '!'
                '।' -> '।'
                '.', '۔', '。' -> '.'
                else -> null
            }
        }
        val expanded = expandEnglishContractions(rawText)
        val norm = normalizeLookupKey(expanded)
        if (norm.isEmpty()) return rawText

        getLearned(srcCode, tgtCode, norm)?.let { return it }
        val baseSrc = srcCode.substringBefore('_')
        if (baseSrc != srcCode) {
            getLearned(baseSrc, tgtCode, norm)?.let { return it }
        }

        lookupExactRow(srcCode, norm, tgtCode)?.let { return applyPunctuation(it, trailingPunct) }
        if (baseSrc != srcCode) {
            lookupExactRow(baseSrc, norm, tgtCode)?.let { return applyPunctuation(it, trailingPunct) }
        }
        if (baseSrc in setOf("bn", "hi", "ur") && "${baseSrc}_latn" != srcCode) {
            lookupExactRow("${baseSrc}_latn", norm, tgtCode)?.let { return applyPunctuation(it, trailingPunct) }
        }

        // Fuzzy stripped conversational fillers retry against learned memory & exact rows
        val fuzzyNorm = stripPoliteFillers(norm)
        if (fuzzyNorm != norm && fuzzyNorm.isNotEmpty()) {
            getLearned(srcCode, tgtCode, fuzzyNorm)?.let { return it }
            getLearned(baseSrc, tgtCode, fuzzyNorm)?.let { return it }
            lookupExactRow(srcCode, fuzzyNorm, tgtCode)?.let { return applyPunctuation(it, trailingPunct) }
            lookupExactRow(baseSrc, fuzzyNorm, tgtCode)?.let { return applyPunctuation(it, trailingPunct) }
        }

        translatePatternClause(expanded, norm, baseSrc, tgtCode)?.let {
            return applyPunctuation(it, trailingPunct)
        }

        val segmented = translateLongestNGram(norm, srcCode, tgtCode)
        return applyPunctuation(segmented, trailingPunct)
    }

    private fun stripPoliteFillers(norm: String): String {
        return norm
            .replace(Regex("^(please|kindly|um|uh|hey|hi|hello|sir|madam|actually|just)\\s+"), "")
            .replace(Regex("\\s+(please|kindly|sir|madam)$"), "")
            .trim()
    }

    private fun lookupExactRow(srcCode: String, normKey: String, tgtCode: String): String? {
        val langMap = dictionaryMaps[srcCode] ?: return null
        val row = langMap[normKey] ?: return null
        val candidate = row[tgtCode]?.takeIf { it.isNotBlank() }
            ?: row["en"]?.takeIf { it.isNotBlank() && srcCode != "en" }
        return candidate?.let { pickBestVariant(it) }
    }

    private fun lookupWordOrStem(srcCode: String, token: String, tgtCode: String): String? {
        val baseSrc = srcCode.substringBefore('_')
        val candidateMaps = buildList {
            add(srcCode)
            if (baseSrc != srcCode) add(baseSrc)
            if (baseSrc in setOf("bn", "hi", "ur")) add("${baseSrc}_latn")
        }

        val stems = generateMorphologicalCandidates(token)
        for (mapCode in candidateMaps) {
            for (cand in stems) {
                lookupExactRow(mapCode, cand, tgtCode)?.let { return it }
                getLearned(mapCode, tgtCode, cand)?.let { return it }
            }
        }
        return null
    }

    private fun generateMorphologicalCandidates(word: String): List<String> {
        val out = LinkedHashSet<String>(6)
        out.add(word)
        if (word.length > 3) {
            if (word.endsWith("ing") && word.length > 4) {
                val base = word.dropLast(3)
                out.add(base)
                out.add("${base}e")
            }
            if (word.endsWith("ed") && word.length > 3) {
                val base = word.dropLast(2)
                out.add(base)
                out.add("${base}e")
            }
            if (word.endsWith("ies") && word.length > 4) {
                out.add(word.dropLast(3) + "y")
            }
            if (word.endsWith("es") && word.length > 3) {
                out.add(word.dropLast(2))
            }
            if (word.endsWith("s") && !word.endsWith("ss")) {
                out.add(word.dropLast(1))
            }
            if (word.endsWith("ly") && word.length > 4) {
                out.add(word.dropLast(2))
            }
        }
        return out.toList()
    }

    private fun translateLongestNGram(norm: String, srcCode: String, tgtCode: String): String {
        val tokens = norm.split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return norm

        val out = mutableListOf<String>()
        var i = 0
        while (i < tokens.size) {
            var matched = false
            val maxLen = minOf(5, tokens.size - i)
            for (len in maxLen downTo 2) {
                val span = tokens.subList(i, i + len).joinToString(" ")
                val hit = getLearned(srcCode, tgtCode, span)
                    ?: lookupExactRow(srcCode, span, tgtCode)
                    ?: if (srcCode.substringBefore('_') != srcCode) {
                        lookupExactRow(srcCode.substringBefore('_'), span, tgtCode)
                    } else null
                if (!hit.isNullOrBlank()) {
                    out.add(hit)
                    i += len
                    matched = true
                    break
                }
            }
            if (!matched) {
                val w = tokens[i]
                val mapped = lookupWordOrStem(srcCode, w, tgtCode)
                out.add(mapped ?: w)
                i++
            }
        }
        return out.joinToString(" ")
    }

    private fun translatePatternClause(rawExpanded: String, norm: String, baseSrc: String, tgtCode: String): String? {
        if (baseSrc != "en") return null

        if (norm.startsWith("my name is ")) {
            val cleanedRaw = rawExpanded.trim().replace(Regex("\\s+"), " ")
            val name = cleanedRaw.drop("my name is ".length)
                .trim()
                .trimEnd('.', '?', '!', '।', ',', ';', ':', '؟', '？', '！', '。', '、')
                .ifBlank { norm.removePrefix("my name is ").trim() }
            if (name.isNotBlank()) {
                return when (tgtCode) {
                    "bn" -> "আমার নাম $name"
                    "hi" -> "मेरा नाम $name है"
                    "ur" -> "میرا نام $name ہے"
                    "ar" -> "اسمي $name"
                    "es" -> "mi nombre es $name"
                    "fr" -> "je m'appelle $name"
                    "de" -> "ich heiße $name"
                    "tr" -> "benim adım $name"
                    else -> null
                }
            }
        }

        if (norm.startsWith("where is ")) {
            val rest = norm.removePrefix("where is ").trim()
            if (rest.isNotBlank()) {
                val x = translateLongestNGram(rest, "en", tgtCode)
                return when (tgtCode) {
                    "bn" -> "$x কোথায়"
                    "hi" -> "$x कहाँ है"
                    "ur" -> "$x کہاں ہے"
                    "ar" -> "أين $x"
                    "es" -> "dónde está $x"
                    "fr" -> "où est $x"
                    "de" -> "wo ist $x"
                    "tr" -> "$x nerede"
                    else -> null
                }
            }
        }

        if (norm.startsWith("i am in ") || norm.startsWith("i am at ")) {
            val rest = norm.removePrefix("i am in ").removePrefix("i am at ").trim()
            if (rest.isNotBlank()) {
                val x = translateLongestNGram(rest, "en", tgtCode)
                return when (tgtCode) {
                    "bn" -> "আমি $x আছি"
                    "hi" -> "मैं $x में हूँ"
                    "ur" -> "میں $x میں ہوں"
                    "ar" -> "أنا في $x"
                    "es" -> "estoy en $x"
                    "fr" -> "je suis à $x"
                    "de" -> "ich bin in $x"
                    else -> null
                }
            }
        }

        if (norm.startsWith("i need ") || norm.startsWith("i want ")) {
            val isNeed = norm.startsWith("i need ")
            val rest = norm.removePrefix(if (isNeed) "i need " else "i want ").trim()
            if (rest.isNotBlank()) {
                val x = translateLongestNGram(rest, "en", tgtCode)
                return when (tgtCode) {
                    "bn" -> if (isNeed) "আমার $x দরকার" else "আমি $x চাই"
                    "hi" -> if (isNeed) "मुझे $x चाहिए" else "मैं $x चाहता हूँ"
                    "ur" -> if (isNeed) "مجھے $x چاہیے" else "میں $x چاہتا ہوں"
                    "ar" -> if (isNeed) "أحتاج إلى $x" else "أريد $x"
                    "es" -> if (isNeed) "necesito $x" else "quiero $x"
                    "fr" -> if (isNeed) "j'ai besoin de $x" else "je veux $x"
                    else -> null
                }
            }
        }

        if (norm.startsWith("i am going to ")) {
            val rest = norm.removePrefix("i am going to ").trim()
            if (rest.isNotBlank()) {
                val x = translateLongestNGram(rest, "en", tgtCode)
                return when (tgtCode) {
                    "bn" -> "আমি $x যাচ্ছি"
                    "hi" -> "मैं $x जा रहा हूँ"
                    "ur" -> "میں $x جا رہا ہوں"
                    "ar" -> "أنا ذاهب إلى $x"
                    "es" -> "voy a $x"
                    "fr" -> "je vais à $x"
                    else -> null
                }
            }
        }

        if (norm.startsWith("can you send ") || norm.startsWith("please send ")) {
            val isCan = norm.startsWith("can you send ")
            val rest = norm.removePrefix(if (isCan) "can you send " else "please send ").trim()
            if (rest.isNotBlank()) {
                val x = translateLongestNGram(rest, "en", tgtCode)
                return when (tgtCode) {
                    "bn" -> "$x পাঠাতে পারবেন"
                    "hi" -> "क्या आप $x भेज सकते हैं"
                    "ur" -> "کیا آپ $x بھیج سکتے ہیں"
                    "ar" -> "هل يمكنك إرسال $x"
                    "es" -> "¿puedes enviar $x?"
                    "fr" -> "pouvez-vous envoyer $x"
                    else -> null
                }
            }
        }

        if (norm.startsWith("i will call you ") || norm.startsWith("call me ")) {
            val isMe = norm.startsWith("call me ")
            val rest = norm.removePrefix(if (isMe) "call me " else "i will call you ").trim()
            if (rest.isNotBlank()) {
                val x = translateLongestNGram(rest, "en", tgtCode)
                return when (tgtCode) {
                    "bn" -> if (isMe) "আমাকে $x কল করবেন" else "আমি আপনাকে $x কল করব"
                    "hi" -> if (isMe) "मुझे $x कॉल करें" else "मैं आपको $x कॉल करूँगा"
                    "ur" -> if (isMe) "مجھے $x کال کریں" else "میں آپ کو $x کال کروں گا"
                    "ar" -> if (isMe) "اتصل بي $x" else "سأتصل بك $x"
                    "es" -> if (isMe) "llámame $x" else "te llamaré $x"
                    "fr" -> if (isMe) "appelez-moi $x" else "je vous appellerai $x"
                    else -> null
                }
            }
        }

        if (norm.startsWith("wait for ")) {
            val rest = norm.removePrefix("wait for ").trim()
            if (rest.isNotBlank()) {
                val x = translateLongestNGram(rest, "en", tgtCode)
                return when (tgtCode) {
                    "bn" -> "$x-এর জন্য অপেক্ষা করুন"
                    "hi" -> "$x का इंतज़ार करें"
                    "ur" -> "$x کا انتظار کریں"
                    "ar" -> "انتظر $x"
                    "es" -> "espera a $x"
                    "fr" -> "attendez $x"
                    else -> null
                }
            }
        }

        if (norm.startsWith("what is your ")) {
            val rest = norm.removePrefix("what is your ").trim()
            if (rest.isNotBlank()) {
                val x = translateLongestNGram(rest, "en", tgtCode)
                return when (tgtCode) {
                    "bn" -> "আপনার $x কী"
                    "hi" -> "आपका $x क्या है"
                    "ur" -> "آپ کا $x کیا ہے"
                    "ar" -> "ما هو $x"
                    "es" -> "¿cuál es tu $x?"
                    "fr" -> "quel est votre $x"
                    else -> null
                }
            }
        }

        return null
    }

    private fun expandEnglishContractions(text: String): String {
        return text
            .replace(Regex("\\bi'm\\b", RegexOption.IGNORE_CASE), "i am")
            .replace(Regex("\\byou're\\b", RegexOption.IGNORE_CASE), "you are")
            .replace(Regex("\\bwe're\\b", RegexOption.IGNORE_CASE), "we are")
            .replace(Regex("\\bthey're\\b", RegexOption.IGNORE_CASE), "they are")
            .replace(Regex("\\bit's\\b", RegexOption.IGNORE_CASE), "it is")
            .replace(Regex("\\bthat's\\b", RegexOption.IGNORE_CASE), "that is")
            .replace(Regex("\\bwhat's\\b", RegexOption.IGNORE_CASE), "what is")
            .replace(Regex("\\bwhere's\\b", RegexOption.IGNORE_CASE), "where is")
            .replace(Regex("\\bhow's\\b", RegexOption.IGNORE_CASE), "how is")
            .replace(Regex("\\bi'll\\b", RegexOption.IGNORE_CASE), "i will")
            .replace(Regex("\\byou'll\\b", RegexOption.IGNORE_CASE), "you will")
            .replace(Regex("\\bdon't\\b", RegexOption.IGNORE_CASE), "do not")
            .replace(Regex("\\bdoesn't\\b", RegexOption.IGNORE_CASE), "does not")
            .replace(Regex("\\bdidn't\\b", RegexOption.IGNORE_CASE), "did not")
            .replace(Regex("\\bcan't\\b", RegexOption.IGNORE_CASE), "cannot")
            .replace(Regex("\\bcannot\\b", RegexOption.IGNORE_CASE), "can not")
            .replace(Regex("\\bwon't\\b", RegexOption.IGNORE_CASE), "will not")
            .replace(Regex("\\bisn't\\b", RegexOption.IGNORE_CASE), "is not")
            .replace(Regex("\\baren't\\b", RegexOption.IGNORE_CASE), "are not")
    }

    private fun normalizeLookupKey(raw: String): String {
        return raw.trim()
            .lowercase()
            .replace(Regex("[.,?!।:;\"“”()\\[\\]{}؟،۔¿¡？！。、]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun applyPunctuation(translated: String, trailingPunct: Char?): String {
        val clean = translated.trim()
        if (clean.isEmpty()) return clean
        if (trailingPunct == null || clean.last() in charArrayOf('?', '؟', '？', '!', '！', '।', '.', '۔', '。')) {
            return clean
        }
        return if (trailingPunct == '?') "$clean?" else clean
    }

    private fun pickBestVariant(text: String): String {
        if (!text.contains('|')) return text
        return text.split('|').firstOrNull()?.trim().orEmpty().ifBlank { text }
    }

    fun summarizeCallTranscript(messages: List<String>, otherLang: String, myLang: String): String {
        if (messages.isEmpty()) return "No translated conversation recorded yet."
        val totalWords = messages.sumOf { it.split(Regex("\\s+")).count { w -> w.isNotBlank() } }
        val latestHighlights = messages.takeLast(3).joinToString(" | ") { msg ->
            msg.trim().take(72)
        }
        return "Summary (${messages.size} turns · ~$totalWords words · $otherLang ↔ $myLang): $latestHighlights"
    }
}
