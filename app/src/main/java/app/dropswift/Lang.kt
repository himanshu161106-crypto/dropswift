package app.dropswift

import android.content.Context

/** App language: 0 = Hinglish, 1 = हिंदी, 2 = English. Chosen on first launch, changeable in Settings. */
object Lang {
    const val HINGLISH = 0
    const val HINDI = 1
    const val ENGLISH = 2

    @Volatile var code = HINGLISH
    val names = arrayOf("Hinglish", "हिंदी", "English")

    fun load(ctx: Context): Boolean {
        val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        code = p.getInt("lang", -1)
        val chosen = code >= 0
        if (!chosen) code = HINGLISH
        return chosen
    }

    fun save(ctx: Context, c: Int) {
        code = c
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putInt("lang", c).apply()
    }

    /** Pick the text for the current language. */
    fun t(hinglish: String, hindi: String, english: String) = when (code) {
        HINDI -> hindi
        ENGLISH -> english
        else -> hinglish
    }

    /** Translate a fixed Hinglish sentence; anything not in the list is shown as it is. */
    fun tr(s: String): String {
        if (code == HINGLISH) return s
        val pair = table[s] ?: return s
        return if (code == HINDI) pair.first else pair.second
    }

    private val table: Map<String, Pair<String, String>> = mapOf(
        "Aayi hui files phone ke Download/DropSwift folder mein hoti hain. Ho jaane ke baad list mein naam pe dabao toh seedha khul jayegi." to Pair(
            "आई हुई फ़ाइलें फ़ोन के Download/DropSwift फ़ोल्डर में होती हैं। पूरा होने के बाद लिस्ट में नाम पर दबाओ, सीधा खुल जाएगी।",
            "Received files are in the phone's Download/DropSwift folder. When done, tap a name in the list to open it."
        ),
        "Ab files Download/DropSwift mein save hongi." to Pair(
            "अब फ़ाइलें Download/DropSwift में सेव होंगी।",
            "Files will now be saved in Download/DropSwift."
        ),
        "Abhi ek kaam chal raha hai. Khatam hone do, ya Cancel/Band karo dabao." to Pair(
            "अभी एक काम चल रहा है। पूरा होने दो, या Cancel दबाओ।",
            "Something is already running. Let it finish, or tap Cancel."
        ),
        "Abhi tak koi transfer nahi hua. Pehla transfer karo, yahan dikhega." to Pair(
            "अभी तक कोई ट्रांसफ़र नहीं हुआ। पहला ट्रांसफ़र करो, यहाँ दिखेगा।",
            "No transfers yet. Your first one will show up here."
        ),
        "Band kar diya." to Pair("बंद कर दिया।", "Stopped."),
        "Bhejne ke liye: Send files dabao, file chuno, QR dikhega. Lene wala: Receive files dabake woh QR scan kare, file aa jayegi. Ek QR ko 3 ya zyada phone scan kar sakte hain." to Pair(
            "भेजने के लिए: Send दबाओ, फ़ाइल चुनो, QR दिखेगा। लेने वाला: Receive दबाकर वह QR स्कैन करे, फ़ाइल आ जाएगी। एक QR को 3 या ज़्यादा फ़ोन स्कैन कर सकते हैं।",
            "To send: tap Send, pick files, a QR appears. To receive: tap Receive and scan that QR. Three or more phones can scan the same QR."
        ),
        "Bhejne wale ne share band kar diya. Jo files aayi thi woh sab save hain." to Pair(
            "भेजने वाले ने शेयर बंद कर दिया। जो फ़ाइलें आई थीं वे सब सेव हैं।",
            "The sender stopped sharing. Everything that arrived is saved."
        ),
        "Bhejne wale phone ko network pe dhoond raha hoon..." to Pair("भेजने वाले फ़ोन को नेटवर्क पर ढूँढ रहा हूँ...", "Looking for the sender on this network..."),
        "Bhejne wale phone se jud raha hoon..." to Pair("भेजने वाले फ़ोन से जुड़ रहा हूँ...", "Connecting to the sender..."),
        "Code galat lag raha hai. Lene wale phone pe jo code dikh raha hai wahi daalo." to Pair(
            "कोड गलत लग रहा है। लेने वाले फ़ोन पर जो कोड दिख रहा है वही डालो।",
            "That code looks wrong. Type the code shown on the receiving phone."
        ),
        "Compression OFF." to Pair("Compression बंद।", "Compression off."),
        "Compression ON. Text, documents jaisi files chhoti hoke jayengi. Photo/video pe asar nahi (woh pehle se dabi hoti hain)." to Pair(
            "Compression चालू। टेक्स्ट, डॉक्यूमेंट जैसी फ़ाइलें छोटी होकर जाएँगी। फ़ोटो/वीडियो पर असर नहीं (वे पहले से दबी होती हैं)।",
            "Compression on. Text and documents travel smaller. Photos and videos are already compressed, so no change there."
        ),
        "Download/DropSwift mein save ho gayi" to Pair("Download/DropSwift में सेव हो गई", "Saved in Download/DropSwift"),
        "Ek QR ko 3 ya zyada phone scan kar sakte hain. Par speed un sab mein bant jaati hai, toh jitne zyada phone, har ek ko utni kam speed." to Pair(
            "एक QR को 3 या ज़्यादा फ़ोन स्कैन कर सकते हैं। पर स्पीड सब में बँट जाती है, जितने ज़्यादा फ़ोन, हर एक को उतनी कम स्पीड।",
            "Three or more phones can scan one QR. The speed is shared, so more phones means less speed for each."
        ),
        "Encryption OFF. Wi-Fi link phir bhi password se surakshit hai." to Pair(
            "Encryption बंद। Wi-Fi लिंक फिर भी पासवर्ड से सुरक्षित है।",
            "Encryption off. The Wi-Fi link is still password protected."
        ),
        "Encryption ON. Har tukda AES-256 se band hoke jayega (paas wale aur hotspot mode mein). Link pehle se password se surakshit hai; yeh upar se ek aur parat hai." to Pair(
            "Encryption चालू। हर टुकड़ा AES-256 से बंद होकर जाएगा। लिंक पहले से पासवर्ड से सुरक्षित है; यह ऊपर से एक और परत है।",
            "Encryption on. Every block is sealed with AES-256. The link already has a password; this is an extra layer."
        ),
        "File dhoondne ke liye mujhe phone ki files dekhne ki ijazat chahiye. Agli screen pe 'Allow access to all files' on karo, wapas aao, aur dobara bolo." to Pair(
            "फ़ाइल ढूँढने के लिए मुझे फ़ोन की फ़ाइलें देखने की इजाज़त चाहिए। अगली स्क्रीन पर 'Allow access to all files' चालू करो, वापस आओ, और दोबारा बोलो।",
            "To search files I need permission to see them. Turn on 'Allow access to all files' on the next screen, come back and ask again."
        ),
        "File ke naam ke kam se kam 2 akshar likho." to Pair("फ़ाइल के नाम के कम से कम 2 अक्षर लिखो।", "Type at least 2 letters of the file name."),
        "Folder ki files gin raha hoon..." to Pair("फ़ोल्डर की फ़ाइलें गिन रहा हूँ...", "Counting the folder's files..."),
        "Google khol diya. Jawab dekh ke wapas aa jao." to Pair("Google खोल दिया। जवाब देखकर वापस आ जाओ।", "Opened Google. Come back when you're done."),
        "History saaf kar di." to Pair("हिस्ट्री साफ़ कर दी।", "History cleared."),
        "Internet se doosre phone ko dhoond raha hoon... Dono phone pe internet on rakho." to Pair(
            "इंटरनेट से दूसरे फ़ोन को ढूँढ रहा हूँ... दोनों फ़ोन पर इंटरनेट चालू रखो।",
            "Finding the other phone over the internet... Keep internet on on both phones."
        ),
        "Is folder mein koi file nahi mili." to Pair("इस फ़ोल्डर में कोई फ़ाइल नहीं मिली।", "No files in this folder."),
        "Jud gaya. File ka intezaar..." to Pair("जुड़ गया। फ़ाइल का इंतज़ार...", "Connected. Waiting for files..."),
        "Koi file nahi chuni. Jab ready ho, dobara button dabao." to Pair("कोई फ़ाइल नहीं चुनी। जब तैयार हो, दोबारा बटन दबाओ।", "No files picked. Tap the button again when ready."),
        "Koi folder nahi chuna." to Pair("कोई फ़ोल्डर नहीं चुना।", "No folder picked."),
        "Kuch likho, jaise \"video bhejo\", \"file leni hai\", \"door bhejna hai\", ya kisi file ka naam." to Pair(
            "कुछ लिखो, जैसे \"वीडियो भेजो\", \"फ़ाइल लेनी है\", \"धीमा क्यों है\", या किसी फ़ाइल का नाम।",
            "Type something, like \"send video\", \"receive\", \"why is it slow\", or a file name."
        ),
        "Kya dhoondna hai? Likho, jaise \"google wifi direct kya hai\"." to Pair(
            "क्या ढूँढना है? लिखो, जैसे \"google wifi direct क्या है\"।",
            "What should I look up? For example \"google what is wifi direct\"."
        ),
        "Lene wala phone isi network pe ho, phir DropSwift se yeh QR scan kare." to Pair(
            "लेने वाला फ़ोन इसी नेटवर्क पर हो, फिर DropSwift से यह QR स्कैन करे।",
            "The receiving phone must be on this network, then scan this QR in DropSwift."
        ),
        "Lene wale phone pe: Receive files → 'Bahut door - internet code se'. Jo code aaye woh yahan daalo." to Pair(
            "लेने वाले फ़ोन पर: Receive → 'बहुत दूर - इंटरनेट कोड'। जो कोड आए वह यहाँ डालो।",
            "On the receiving phone: Receive → 'Far away - internet code'. Type that code here."
        ),
        "Link baar-baar toot raha tha, isliye maine door tak chalne wala 2.4 GHz link bana diya. Jude hue phone apne-aap wapas judenge, jahan ruke the wahin se (speed kam hogi)." to Pair(
            "लिंक बार-बार टूट रहा था, इसलिए मैंने दूर तक चलने वाला 2.4 GHz लिंक बना दिया। जुड़े फ़ोन अपने-आप वापस जुड़ेंगे, जहाँ रुके थे वहीं से (स्पीड कम होगी)।",
            "The link kept breaking, so I switched to the longer-reaching 2.4 GHz link. Phones will reconnect and continue where they stopped (slower)."
        ),
        "Link bana raha hoon..." to Pair("लिंक बना रहा हूँ...", "Creating the link..."),
        "Namaste! File bhejni hai ya leni hai?" to Pair("नमस्ते! फ़ाइल भेजनी है या लेनी है?", "Hi! Sending or receiving?"),
        "Namaste! File bhejni hai ya leni hai?\nButton dabao, ya neeche likh ke bolo: \"video bhejo\"." to Pair(
            "नमस्ते! फ़ाइल भेजनी है या लेनी है?\nबटन दबाओ, या नीचे लिखकर बोलो: \"वीडियो भेजो\"।",
            "Hi! Sending or receiving?\nTap a button, or type below: \"send video\"."
        ),
        "Naya password ban gaya. Purane jude phone ab bina QR nahi jud sakte." to Pair(
            "नया पासवर्ड बन गया। पुराने जुड़े फ़ोन अब बिना QR नहीं जुड़ सकते।",
            "New password made. Phones that joined before now need a fresh QR."
        ),
        "Paas wale mode mein file seedhi phone se phone jaati hai, kisi server pe nahi. Har baar naya random password wala link banta hai, sirf QR scan karne wala jud sakta hai, aur har file SHA-256 se jaanchi jaati hai." to Pair(
            "पास वाले मोड में फ़ाइल सीधी फ़ोन से फ़ोन जाती है, किसी सर्वर पर नहीं। लिंक पासवर्ड वाला होता है, सिर्फ़ QR स्कैन करने वाला जुड़ सकता है, और हर फ़ाइल SHA-256 से जाँची जाती है।",
            "Nearby mode sends files phone to phone, never through a server. The link has a password, only someone who scans the QR can join, and every file is checked with SHA-256."
        ),
        "Paas wale mode mein internet ya data bilkul nahi lagta, bas dono phone ka Wi-Fi on hona chahiye. Internet sirf 'Bahut door' wale mode mein lagta hai." to Pair(
            "पास वाले मोड में इंटरनेट या डेटा बिल्कुल नहीं लगता, बस दोनों फ़ोन का Wi-Fi चालू हो। इंटरनेट सिर्फ़ 'बहुत दूर' वाले मोड में लगता है।",
            "Nearby mode uses no internet or data at all, just Wi-Fi switched on. Only 'Far away' mode needs internet."
        ),
        "Pause kar diya. Jo aa chuka hai woh safe hai. Resume dabao toh wahin se shuru hoga." to Pair(
            "रोक दिया। जो आ चुका है वह सुरक्षित है। Resume दबाओ तो वहीं से शुरू होगा।",
            "Paused. What arrived is safe. Tap Resume to continue from there."
        ),
        "QR scan nahi hua. Camera ko bhejne wale phone ke QR ke saamne rakho aur dobara try karo." to Pair(
            "QR स्कैन नहीं हुआ। कैमरा भेजने वाले फ़ोन के QR के सामने रखो और दोबारा कोशिश करो।",
            "QR not scanned. Point the camera at the sender's QR and try again."
        ),
        "QR theek se nahi padha gaya. Dobara scan karo." to Pair("QR ठीक से नहीं पढ़ा गया। दोबारा स्कैन करो।", "Couldn't read the QR. Scan again."),
        "Ready! Lene wala phone pehle isi hotspot ya Wi-Fi se juda ho. Phir uspe DropSwift → Receive → 'Paas mein' → yeh QR scan karo." to Pair(
            "तैयार! लेने वाला फ़ोन पहले इसी हॉटस्पॉट या Wi-Fi से जुड़ा हो। फिर उस पर DropSwift → Receive → 'पास में' → यह QR स्कैन करो।",
            "Ready! The receiver must first join this hotspot or Wi-Fi. Then DropSwift → Receive → 'Nearby' → scan this QR."
        ),
        "Ready! Lene wale phone pe DropSwift → Receive → yeh QR scan karo. 3 ya zyada phone bhi ek-ek karke scan kar sakte hain." to Pair(
            "तैयार! लेने वाले फ़ोन पर DropSwift → Receive → यह QR स्कैन करो। 3 या ज़्यादा फ़ोन भी एक-एक करके स्कैन कर सकते हैं।",
            "Ready! On the receiving phone: DropSwift → Receive → scan this QR. More phones can scan it one by one."
        ),
        "Ready! iPhone: 1) camera se yeh QR scan karke Wi-Fi Join karo. 2) Neeche 'iPhone ya laptop' dabao aur doosra QR scan karo. 3) Safari ke page pe 'Is phone ko file bhejo' se file chuno." to Pair(
            "तैयार! iPhone: 1) कैमरा से यह QR स्कैन करके Wi-Fi Join करो। 2) नीचे 'iPhone या लैपटॉप' दबाओ और दूसरा QR स्कैन करो। 3) Safari के पेज पर फ़ाइल चुनो।",
            "Ready! iPhone: 1) scan this QR with the camera and Join the Wi-Fi. 2) Tap 'iPhone or laptop' below and scan the second QR. 3) Pick files on the Safari page."
        ),
        "Resume kar raha hoon..." to Pair("फिर से शुरू कर रहा हूँ...", "Resuming..."),
        "Silent mode OFF." to Pair("Silent mode बंद।", "Silent mode off."),
        "Silent mode ON. Notification chhupa rahega aur vibration nahi hoga. Android ka niyam hai ki background transfer ke liye notification poori tarah hat nahi sakta." to Pair(
            "Silent mode चालू। नोटिफ़िकेशन छुपा रहेगा और वाइब्रेशन नहीं होगा। Android के नियम से बैकग्राउंड ट्रांसफ़र का नोटिफ़िकेशन पूरी तरह नहीं हट सकता।",
            "Silent mode on. The notification stays hidden with no vibration. Android requires some notification for background transfers."
        ),
        "Speed ke liye: 1) dono phone paas rakho, 2) dono ko ghar ke Wi-Fi router se disconnect karo, 3) battery saver band karo, 4) jo phone tez hai usse bhejo. Ek saath 3 phone lenge toh speed teeno mein bantegi." to Pair(
            "स्पीड के लिए: 1) दोनों फ़ोन पास रखो, 2) दोनों को घर के Wi-Fi राउटर से हटाओ, 3) बैटरी सेवर बंद करो, 4) जो फ़ोन तेज़ है उससे भेजो। एक साथ 3 फ़ोन लेंगे तो स्पीड तीनों में बँटेगी।",
            "For speed: 1) keep both phones close, 2) disconnect both from the home router, 3) turn off battery saver, 4) send from the faster phone. Three receivers at once share the speed."
        ),
        "Swifty ki salah: phone router se bhi juda hai aur woh alag channel pe hai, isse speed aadhi ho sakti hai. Router se disconnect karke bhejo." to Pair(
            "Swifty की सलाह: फ़ोन राउटर से भी जुड़ा है और वह अलग चैनल पर है, इससे स्पीड आधी हो सकती है। राउटर से हटाकर भेजो।",
            "Swifty's tip: this phone is also on a router using another channel, which can halve the speed. Disconnect from the router."
        ),
        "Tayyar kar raha hoon..." to Pair("तैयार कर रहा हूँ...", "Getting ready..."),
        "Theek hai! Bhejne wale phone ka QR scan karo." to Pair("ठीक है! भेजने वाले फ़ोन का QR स्कैन करो।", "OK! Scan the sender's QR."),
        "Theek hai, internet se lete hain." to Pair("ठीक है, इंटरनेट से लेते हैं।", "OK, receiving over the internet."),
        "Theek hai, rok diya." to Pair("ठीक है, रोक दिया।", "OK, stopped."),
        "Wapas jud gaya. Jahan ruka tha wahin se le raha hoon..." to Pair("वापस जुड़ गया। जहाँ रुका था वहीं से ले रहा हूँ...", "Reconnected. Continuing from where it stopped..."),
        "Wi-Fi band hai. Wi-Fi on karo, phir dobara button dabao." to Pair("Wi-Fi बंद है। Wi-Fi चालू करो, फिर दोबारा बटन दबाओ।", "Wi-Fi is off. Turn it on and tap again."),
        "Yaad rakhe phone bhool gaya." to Pair("याद रखे फ़ोन भूल गया।", "Forgot the remembered phones."),
        "Yeh DropSwift ka QR nahi hai. Bhejne wale phone pe Send files → file chuno → 'Paas mein'. Jo QR aata hai woh scan karo." to Pair(
            "यह DropSwift का QR नहीं है। भेजने वाले फ़ोन पर Send → फ़ाइल चुनो → 'पास में'। जो QR आए वह स्कैन करो।",
            "That's not a DropSwift QR. On the sender: Send → pick files → 'Nearby'. Scan the QR that appears."
        ),
        "Yeh QR DropSwift wale phone aur iPhone camera dono scan kar sakte hain." to Pair(
            "यह QR DropSwift वाला फ़ोन और iPhone कैमरा दोनों स्कैन कर सकते हैं।",
            "Both DropSwift phones and the iPhone camera can scan this QR."
        ),
        "Yeh code bhejne wale ko batao. Woh Send files → file chun ke 'Bahut door - internet code se' chunega aur yeh code daalega. Is screen ko khula rakho." to Pair(
            "यह कोड भेजने वाले को बताओ। वह Send → फ़ाइल चुनकर 'बहुत दूर - इंटरनेट कोड' चुनेगा और यह कोड डालेगा। यह स्क्रीन खुली रखो।",
            "Tell this code to the sender. They pick files, choose 'Far away - internet code' and type it. Keep this screen open."
        ),
        "Yeh mujhe pakka nahi pata. Google pe dhoond ke dikhaun?" to Pair("यह मुझे पक्का नहीं पता। Google पर ढूँढकर दिखाऊँ?", "I'm not sure about that. Search Google?"),
        "beech mein link toot gaya. Phone door ho gaye, ya doosre phone pe app band ho gaya. Paas aake dobara bhejo." to Pair(
            "बीच में लिंक टूट गया। फ़ोन दूर हो गए, या दूसरे फ़ोन पर ऐप बंद हो गया। पास आकर दोबारा भेजो।",
            "the link broke midway. The phones moved apart, or the app closed on the other phone. Come closer and send again."
        ),
        "bhejne wala phone is network pe nahi mila. Dono phone ek hi hotspot ya Wi-Fi pe hone chahiye. Lene wale phone ko pehle bhejne wale ke hotspot se jodo, phir QR scan karo." to Pair(
            "भेजने वाला फ़ोन इस नेटवर्क पर नहीं मिला। दोनों फ़ोन एक ही हॉटस्पॉट या Wi-Fi पर हों। पहले भेजने वाले के हॉटस्पॉट से जुड़ो, फिर QR स्कैन करो।",
            "the sender isn't on this network. Both phones must be on the same hotspot or Wi-Fi. Join the sender's hotspot first, then scan."
        ),
        "bhejne wale phone pe purana DropSwift hai. Dono phone pe naya version install karo." to Pair(
            "भेजने वाले फ़ोन पर पुराना DropSwift है। दोनों फ़ोन पर नया वर्ज़न इंस्टॉल करो।",
            "the sender has an old DropSwift. Install the new version on both phones."
        ),
        "bhejne wale phone se jud nahi paya. Dono phone paas rakho, uska QR khula rakho, aur dobara scan karo." to Pair(
            "भेजने वाले फ़ोन से जुड़ नहीं पाया। दोनों फ़ोन पास रखो, उसका QR खुला रखो, और दोबारा स्कैन करो।",
            "couldn't connect to the sender. Keep the phones close, keep its QR open, and scan again."
        ),
        "bhejne wale phone tak pahunch nahi paya. Dono phone paas laao, bhejne wale pe QR khula rakho, phir dobara scan karo." to Pair(
            "भेजने वाले फ़ोन तक पहुँच नहीं पाया। दोनों फ़ोन पास लाओ, भेजने वाले पर QR खुला रखो, फिर दोबारा स्कैन करो।",
            "couldn't reach the sender. Bring the phones closer, keep the QR open, and scan again."
        ),
        "browser nahi khul raha. Internet aur browser app check karo." to Pair("ब्राउज़र नहीं खुल रहा। इंटरनेट और ब्राउज़र ऐप जाँचो।", "the browser won't open. Check internet and the browser app."),
        "dono ke internet seedha link nahi banne de rahe. Aksar mobile data pe hota hai. Ek phone ko Wi-Fi pe laake dobara try karo." to Pair(
            "दोनों के इंटरनेट सीधा लिंक नहीं बनने दे रहे। अक्सर मोबाइल डेटा पर होता है। एक फ़ोन को Wi-Fi पर लाकर दोबारा कोशिश करो।",
            "the two internet connections won't allow a direct link (common on mobile data). Put one phone on Wi-Fi and try again."
        ),
        "dono phone pe alag-alag version hai. Dono pe naya DropSwift install karo." to Pair(
            "दोनों फ़ोन पर अलग-अलग वर्ज़न है। दोनों पर नया DropSwift इंस्टॉल करो।",
            "the phones have different versions. Install the new DropSwift on both."
        ),
        "file raste mein kharab ho gayi (SHA-256 match nahi hua), isliye maine use hata diya. Dobara bhejo." to Pair(
            "फ़ाइल रास्ते में खराब हो गई (SHA-256 मेल नहीं खाया), इसलिए मैंने उसे हटा दिया। दोबारा भेजो।",
            "a file got damaged on the way (SHA-256 didn't match), so I removed it. Send again."
        ),
        "file save nahi ho payi. Storage mein jagah aur permission check karo." to Pair(
            "फ़ाइल सेव नहीं हो पाई। स्टोरेज में जगह और इजाज़त जाँचो।",
            "couldn't save the file. Check storage space and permission."
        ),
        "folder chunne wali screen nahi khul rahi." to Pair("फ़ोल्डर चुनने वाली स्क्रीन नहीं खुल रही।", "the folder chooser won't open."),
        "iPhone ya laptop pe app nahi chahiye. Is phone pe Send files dabao, file chuno, 'Paas mein' chuno. Phir QR ke neeche 'iPhone ya laptop' dabao, main steps bataunga." to Pair(
            "iPhone या लैपटॉप पर ऐप नहीं चाहिए। इस फ़ोन पर Send दबाओ, फ़ाइल चुनो, 'पास में' चुनो। फिर QR के नीचे 'iPhone या लैपटॉप' दबाओ, मैं स्टेप बताऊँगा।",
            "No app needed on iPhone or laptop. Tap Send here, pick files, choose 'Nearby'. Then tap 'iPhone or laptop' under the QR and I'll guide you."
        ),
        "ijazat nahi mili. Bina ijazat ke yeh kaam nahi ho sakta. Dobara button dabao aur Allow karo." to Pair(
            "इजाज़त नहीं मिली। बिना इजाज़त के यह काम नहीं हो सकता। दोबारा बटन दबाओ और Allow करो।",
            "permission wasn't given. This can't work without it. Tap again and choose Allow."
        ),
        "internet nahi chal raha. Data ya Wi-Fi check karke dobara try karo." to Pair(
            "इंटरनेट नहीं चल रहा। डेटा या Wi-Fi जाँचकर दोबारा कोशिश करो।",
            "the internet isn't working. Check data or Wi-Fi and try again."
        ),
        "is file ko kholne wala koi app phone mein nahi hai." to Pair("इस फ़ाइल को खोलने वाला कोई ऐप फ़ोन में नहीं है।", "no app on this phone can open this file."),
        "is file ko padhne ki ijazat nahi mili. File dobara chun ke bhejo." to Pair(
            "इस फ़ाइल को पढ़ने की इजाज़त नहीं मिली। फ़ाइल दोबारा चुनकर भेजो।",
            "no permission to read this file. Pick it again and send."
        ),
        "is phone mein Wi-Fi Direct nahi hai, toh paas wala mode nahi chalega. Internet wala mode use karo." to Pair(
            "इस फ़ोन में Wi-Fi Direct नहीं है, तो पास वाला मोड नहीं चलेगा। इंटरनेट वाला मोड इस्तेमाल करो।",
            "this phone has no Wi-Fi Direct, so nearby mode won't work. Use internet mode."
        ),
        "phone ka storage bhar gaya. Thodi jagah khaali karke dobara lo." to Pair(
            "फ़ोन का स्टोरेज भर गया। थोड़ी जगह खाली करके दोबारा लो।",
            "the phone's storage is full. Free some space and receive again."
        ),
        "pichhli baar app achanak band ho gaya tha. Yeh app ki galti hai, aapke phone ki nahi. Neeche ka text app banane wale ko bhej do." to Pair(
            "पिछली बार ऐप अचानक बंद हो गया था। यह ऐप की गलती है, आपके फ़ोन की नहीं। नीचे का टेक्स्ट ऐप बनाने वाले को भेज दो।",
            "the app closed suddenly last time. That's the app's fault, not your phone's. Send the text below to the developer."
        ),
        "pichla transfer abhi poori tarah band nahi hua. 5 second ruk ke dobara try karo." to Pair(
            "पिछला ट्रांसफ़र अभी पूरी तरह बंद नहीं हुआ। 5 सेकंड रुककर दोबारा कोशिश करो।",
            "the last transfer hasn't fully closed. Wait 5 seconds and try again."
        ),
        "saara data bhej diya, par aakhri second mein link toot gaya, isliye doosre phone se 'mil gaya' ki khabar nahi aayi. Doosre phone pe Download/DropSwift check karo." to Pair(
            "सारा डेटा भेज दिया, पर आखिरी सेकंड में लिंक टूट गया, इसलिए दूसरे फ़ोन से 'मिल गया' की खबर नहीं आई। दूसरे फ़ोन पर Download/DropSwift देखो।",
            "all data was sent, but the link broke at the last second, so the 'received' reply never came. Check Download/DropSwift on the other phone."
        ),
        "share karne wala koi app nahi mila." to Pair("शेयर करने वाला कोई ऐप नहीं मिला।", "no app to share with."),
        "yeh phone files dekhne ki ijazat wali screen nahi khol raha. 'Send files' button se file chun lo." to Pair(
            "यह फ़ोन फ़ाइलें देखने की इजाज़त वाली स्क्रीन नहीं खोल रहा। 'Send' बटन से फ़ाइल चुन लो।",
            "this phone won't open the file-access screen. Pick files with the Send button."
        ),
        "yeh phone kisi Wi-Fi pe nahi hai aur hotspot bhi band hai. Phone ka hotspot on karo (hotspot settings mein band 5 GHz chuno), ya dono phone ek hi Wi-Fi se jodo. Phir dobara try karo." to Pair(
            "यह फ़ोन किसी Wi-Fi पर नहीं है और हॉटस्पॉट भी बंद है। फ़ोन का हॉटस्पॉट चालू करो (5 GHz चुनो), या दोनों फ़ोन एक ही Wi-Fi से जोड़ो। फिर दोबारा कोशिश करो।",
            "this phone isn't on Wi-Fi and its hotspot is off. Turn on the hotspot (choose 5 GHz), or put both phones on the same Wi-Fi. Then try again."
        )
    )
}
