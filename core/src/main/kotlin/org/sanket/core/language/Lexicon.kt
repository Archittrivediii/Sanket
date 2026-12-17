package org.sanket.core.language

import org.sanket.core.protocol.Flag
import org.sanket.core.protocol.Need

internal enum class Kind {
    /** Something wrong with a person: "nobody is hurt" cancels it. */
    CONDITION,

    /** Something lacking: "no food" and "khana nahi hai" still mean that it is needed. */
    SUPPLY,

    /** Only stops a "not" from reaching something else. */
    NEUTRAL,
}

/**
 * What the rules look for. Each list gives English, Hinglish and Hindi, including English words as a
 * Hindi speech recogniser writes them. When unsure, include: a person can remove a wrong chip, but a
 * missed Medical or Rescue may cost a life.
 */
internal enum class Concept(val need: Need?, val flag: Flag?, val kind: Kind, vararg lists: String) {
    TRAPPED(
        Need.RESCUE, null, Kind.CONDITION,
        "trapped|stuck|stranded|buried|pinned|rubble|debris|jammed|locked in",
        "fas|fasa|fase|fasi|fans|fansa|fanse|fansi|fasna|daba|dabe|dabi|dab gay*|dab ga*|malba|malbe|atka|atke|atki",
        "फसा|फसे|फसी|फस|दबा|दबे|दबी|दब गए|दब गये|दब गया|दब गई|मलबा|मलबे|अटके|ट्रैप्ड|ट्रैप|स्टक",
    ),
    GET_OUT(
        Need.RESCUE, null, Kind.SUPPLY,
        "rescue*|evacuate*|save us|save me|get us out|get me out|pull us out|cannot get out|cant get out|not get out" +
            "|unable to get out|cannot escape|cant escape|cannot come out|cant come out",
        "nikalo|nikaliye|nikal do|nikal lo|nikal dijiye|bachao|bachaiye|bacha lo|bahar nahi|nikal nahi|nahi nikal",
        "निकालो|निकालिए|निकाल दो|निकाल लो|बचाओ|बचाइए|बचा लो|बाहर नहीं|निकल नहीं|नहीं निकल|रेस्क्यू",
    ),
    COLLAPSE(
        Need.RESCUE, null, Kind.SUPPLY,
        "collapse*|cave in|caved in|landslide|earthquake",
        "building ~ gir*|imarat ~ gir*|makan ~ gir*|ghar ~ gir*|deewar ~ gir*|diwar ~ gir*|chhat ~ gir*|bhukamp",
        "बिल्डिंग ~ गिर*|इमारत ~ गिर*|मकान ~ गिर*|घर ~ गिर*|दीवार ~ गिर*|छत ~ गिर*|भूकंप",
    ),
    DANGER(
        Need.RESCUE, null, Kind.CONDITION,
        "fire|on fire|flood*|drown*|sinking|water ~ rising|water ~ rise*|water ~ entering|water ~ coming|water level",
        "aag lag*|aag me|doob|doob*|sailab|baadh aa*|baadh ka paani|baadh me|baadh mein" +
            "|paani ~ badh*|paani ~ ghus*|paani ~ bhar*|paani ~ aa raha|paani ~ aa gaya|paani ~ chadh*|paani me|paani mein",
        "आग|डूब*|सैलाब|बाढ़|पानी ~ बढ़*|पानी ~ घुस*|पानी ~ भर*|पानी ~ आ रहा|पानी ~ आ गया|पानी ~ चढ़*|पानी में|फ्लड",
    ),
    INJURY(
        Need.MEDICAL, null, Kind.CONDITION,
        "injur*|hurt|wound*|fractur*|broken leg|broken arm|broken bone|burnt|burned|burns",
        "chot|chotein|ghayal|zakhmi|jakhmi|zakhm|haddi|jal gay*",
        "चोट|चोटें|घायल|जख्मी|ज़ख्म|हड्डी|जल गया|जल गई|इंजर्ड|इंजरी",
    ),
    BLEEDING(
        Need.MEDICAL, Flag.SEVERE_BLEEDING, Kind.CONDITION,
        "bleed*|blood|losing blood|bleeding wont stop|bleeding not stopping",
        "khoon|khoon nahi ruk*|khoon ruk nahi|khoon band nahi",
        "खून|खून नहीं रुक*|खून रुक नहीं|खून बंद नहीं|ब्लीडिंग",
    ),
    UNCONSCIOUS(
        Need.MEDICAL, Flag.BREATHING_OR_UNCONSCIOUS, Kind.CONDITION,
        "unconscious|fainted|not conscious|not respond*|unresponsive|not waking",
        "behosh|behoshi|hosh nahi|hosh me nahi|hosh mein nahi",
        "बेहोश|बेहोशी|होश नहीं|होश में नहीं|अनकॉन्शियस",
    ),
    BREATHING(
        Need.MEDICAL, Flag.BREATHING_OR_UNCONSCIOUS, Kind.SUPPLY,
        "breath|breathe|breathing|breathless*|suffocat*|choking|asthma|not breathing",
        "saans|sans|saans nahi|saans ~ nahi|dam ghut*|dum ghut*",
        "सांस|सांस नहीं|सांस ~ नहीं|साँस|श्वास|दम घुट*|अस्थमा",
    ),
    ILLNESS(
        Need.MEDICAL, null, Kind.CONDITION,
        "sick|ill|fever|pain|vomit*|diarrh*|heart attack|stroke|seizure*|snake*|chest pain|diabet*|infection",
        "bimar|bukhar|dard|ulti|daura|tabiyat|tabiyat kharab|tabiyat ~ nahi|saanp|dast",
        "बीमार|बुखार|दर्द|उल्टी|दौरा|तबीयत|तबियत|तबीयत ~ नहीं|तबियत ~ नहीं|सांप|दस्त|फीवर",
    ),
    MEDICINE(
        Need.MEDICAL, null, Kind.SUPPLY,
        "medical*|medicine*|doctor*|ambulance*|hospital|first aid|bandage*|inhaler|nurse|dialysis",
        "dawai|dawa|dawaiyan|dawaai|davai|ilaaj|ilaj|aspatal",
        "दवाई|दवा|दवाइयां|दवाइयाँ|डॉक्टर|डाक्टर|एंबुलेंस|एम्बुलेंस|अस्पताल|इलाज|हॉस्पिटल|मेडिसिन|मेडिकल",
    ),
    INSULIN(Need.MEDICAL, Flag.INSULIN, Kind.SUPPLY, "insulin|इंसुलिन|इन्सुलिन"),
    OXYGEN(Need.MEDICAL, Flag.OXYGEN, Kind.SUPPLY, "oxygen|oxigen|ऑक्सीजन|आक्सीजन"),
    PREGNANT(
        Need.MEDICAL, Flag.PREGNANT, Kind.CONDITION,
        "pregnan*|in labour|in labor|labour pain*|labor pain*|giving birth|delivery",
        "garbhvati|garbhwati|hamila|pet se hai",
        "गर्भवती|गर्भवति|हामिला|प्रेग्नेंट|प्रेगनेंट|डिलीवरी|प्रसव",
    ),
    INFANT(
        null, Flag.INFANT, Kind.NEUTRAL,
        "baby|babies|infant*|newborn*|new born",
        "chhota bachcha|chhoti bachchi|chhote bachche|navjaat|nanha|shishu|doodh peeta",
        "छोटा बच्चा|छोटी बच्ची|छोटे बच्चे|नवजात|शिशु|बेबी|दूध पीता",
    ),
    ELDERLY(
        null, Flag.ELDERLY, Kind.NEUTRAL,
        "elderly|old man|old woman|old lady|old people|old age|grandmother|grandfather|grandma|grandpa|senior citizen*",
        "dadi|dada|dadaji|dadiji|nani|nana|naniji|nanaji|buzurg|bujurg|boodha|boodhi|boodhe|budha|budhi|budhe",
        "दादी|दादा|दादाजी|दादीजी|नानी|नाना|बुजुर्ग|बुज़ुर्ग|बूढ़ा|बूढ़ी|बूढ़े|वृद्ध",
    ),
    MOBILITY(
        null, Flag.MOBILITY, Kind.NEUTRAL,
        "wheelchair|wheel chair|disabled|paraly*|bedridden|cannot walk|cant walk|unable to walk|not walk" +
            "|cannot move|cant move|unable to move",
        "chal nahi|chal ~ nahi|nahi chal|hil nahi|viklang|divyang|lakwa",
        "चल नहीं|चल ~ नहीं|नहीं चल|हिल नहीं|व्हीलचेयर|व्हील चेयर|विकलांग|दिव्यांग|लकवा",
    ),
    FOOD(
        Need.FOOD, null, Kind.SUPPLY,
        "food|hungry|starving|ration|milk|eat|meal*",
        "khana|khane|bhojan|bhookh|bhook|bhookhe|bhooke|bhookha|roti|khaya|doodh|rashan",
        "खाना|खाने|भोजन|भूख|भूखे|भूखा|भूखी|रोटी|राशन|खाया|दूध|फूड",
    ),
    WATER(
        Need.WATER, null, Kind.SUPPLY,
        "water|drinking water|thirsty|paani nahi|paani khatam|peene ~ paani|pine ~ paani|paani|pyaas|pyaase|pyaasa",
        "पानी|पानी नहीं|पानी खत्म|पीने ~ पानी|प्यास|प्यासे|प्यासा|वाटर",
    ),
    SHELTER(
        Need.SHELTER, null, Kind.SUPPLY,
        "shelter|tent|tents|blanket*|homeless|tarpaulin|place to sleep|place to stay|place to live|somewhere to stay",
        "rehne|rahne|rehna ~ jagah|sone ki jagah|beghar|kambal|tirpal|ghar toot*|makan toot*",
        "रहने|सोने की जगह|बेघर|कंबल|कम्बल|तिरपाल|टेंट|टैंट|शेल्टर|घर टूट*|मकान टूट*",
    ),
    OTHER(
        Need.OTHER, null, Kind.SUPPLY,
        "generator|charge|charger|charging|electricity|power cut|torch|fuel|petrol|diesel|clothes|toilet" +
            "|road ~ blocked|road ~ closed",
        "bijli|kapde|rasta band|rasta ~ band|sadak ~ band",
        "जनरेटर|चार्ज|चार्जर|बिजली|कपड़े|रास्ता ~ बंद|सड़क ~ बंद|टॉर्च|पेट्रोल|डीजल",
    ),
    SAFE(
        Need.REPORTS_SAFE, null, Kind.CONDITION,
        "all safe|safe now|we are safe|i am safe|im safe|everyone ~ safe|everybody ~ safe|we are fine|we are ok" +
            "|we are okay|everyone ~ fine|cancel ~ request|cancel ~ sos|no help needed|dont need help|do not need help",
        "sab surakshit|hum surakshit|main surakshit|sab theek|sab thik|hum theek|hum thik|main theek|sab safe|hum safe" +
            "|madad ~ zarurat nahi|madad nahi chahiye",
        "सब सुरक्षित|हम सुरक्षित|मैं सुरक्षित|सब ठीक|हम ठीक|मैं ठीक|सब सेफ|हम सेफ|मदद ~ जरूरत नहीं|मदद नहीं चाहिए",
    ),
    UNWELL(null, null, Kind.NEUTRAL, "madad|help|मदद|हेल्प");

    val phrases: List<Phrase> = phrases(*lists)
}

private fun numbers(vararg entries: Pair<Int, String>): Map<String, Int> =
    entries.flatMap { (value, words) -> words.split("|").map { tokens(it).single() to value } }.toMap()

internal val NUMBERS = numbers(
    1 to "one|ek|a|an|एक|वन", 2 to "two|do|दो|टू|dono|दोनों|both", 3 to "three|teen|तीन|थ्री",
    4 to "four|char|chaar|चार|फोर", 5 to "five|panch|paanch|पांच|पाँच|पाच|फाइव", 6 to "six|chhe|chhah|cheh|छह|छः|छे|सिक्स",
    7 to "seven|saat|सात|सेवन", 8 to "eight|aath|आठ|एट", 9 to "nine|nau|नौ|नाइन", 10 to "ten|das|दस|टेन",
    11 to "eleven|gyarah|ग्यारह", 12 to "twelve|barah|बारह", 13 to "thirteen|terah|तेरह", 14 to "fourteen|chaudah|चौदह",
    15 to "fifteen|pandrah|पंद्रह|पन्द्रह", 16 to "sixteen|solah|सोलह", 17 to "seventeen|satrah|सत्रह",
    18 to "eighteen|atharah|अठारह", 19 to "nineteen|unnis|उन्नीस", 20 to "twenty|bees|बीस",
    25 to "pachees|पच्चीस", 30 to "thirty|tees|तीस", 40 to "forty|chalis|चालीस", 50 to "fifty|pachas|पचास",
    100 to "hundred|sau|सौ",
)

internal val ORDINALS = numbers(
    1 to "first|pehli|pahli|पहली|पहले|फर्स्ट", 2 to "second|doosri|dusri|दूसरी|दूसरे|सेकंड",
    3 to "third|teesri|tisri|तीसरी|तीसरे|थर्ड", 4 to "fourth|chauthi|चौथी|चौथे|फोर्थ",
    5 to "fifth|paanchvi|panchvi|paanchwi|पांचवी|पाँचवीं|पांचवे|फिफ्थ", 6 to "sixth|chhathi|chhatthi|छठी|छठवीं|छठे",
    7 to "seventh|saatvi|saatwi|सातवीं|सातवे", 8 to "eighth|aathvi|aathwi|आठवीं|आठवे",
    9 to "ninth|nauvi|nauwi|नौवीं", 10 to "tenth|dasvi|daswi|दसवीं",
)

private fun words(list: String) = list.split("|").map { tokens(it).single() }.toSet()

internal val ORDINAL_ENDINGS = words("st|nd|rd|th|vi|wi|vin|win|वी|वीं|वे")
internal val FLOOR_WORDS = words("floor|storey|story|manzil|manjil|mala|मंजिल|मंज़िल|माला|फ्लोर")
internal val ON = words("par|pe|pr|पर|पे")
internal val ROOF = phrases(
    "on ~ roof|on ~ rooftop|on ~ terrace|roof par|roof pe|terrace par|terrace pe|chhat par|chhat pe|chhat ke upar" +
        "|छत पर|छत पे|छत के ऊपर|रूफ पर",
)
internal val GROUND = phrases("ground floor|ground manzil|ग्राउंड फ्लोर")
internal val BASEMENT = phrases("basement|tehkhana|tehkhane|तहखाना|तहखाने|बेसमेंट")

internal val PEOPLE = words(
    "log|logo|logon|people|person|persons|adult|adults|child|children|kids|kid|men|man|women|woman|members|patients" +
        "|baby|babies|boys|girls|aadmi|aurat|auraten|mahila|mahilayen|bachcha|bachche|bachchi|bachchon|jan|jane|sadasya" +
        "|लोग|लोगों|लोगो|आदमी|औरत|औरतें|महिला|महिलाएं|बच्चा|बच्चे|बच्ची|बच्चों|व्यक्ति|जन|जने|सदस्य",
)
internal val US = words("us|them|इनमें")
internal val GROUP = words("we|us|our|hum|ham|hamara|humara|family|parivar|log|people|everyone|sab|हम|हमें|हमारा|परिवार|लोग|सब")
internal val WE_ARE = phrases("we are|hum|ham|family of|parivar me|हम|परिवार में")
internal val RELATIVES = listOf(
    words("papa|pitaji|pita|father|dad|abbu|baap|पापा|पिताजी|पिता|फादर"),
    words("mummy|mother|mom|mum|maa|ammi|mata|मम्मी|मां|माँ|माताजी|मदर"),
    words("wife|biwi|patni|वाइफ|बीवी|पत्नी"), words("husband|pati|पति|हस्बैंड"),
    words("dadi|dadiji|nani|naniji|grandmother|grandma|दादी|दादीजी|नानी"),
    words("dada|dadaji|nana|nanaji|grandfather|grandpa|दादा|दादाजी|नाना"),
    words("brother|bhai|bhaiya|भाई"), words("sister|behen|behan|bahan|बहन"),
    words("beta|son|बेटा|बेटे"), words("beti|daughter|बेटी"), words("uncle|chacha|चाचा|अंकल"), words("aunty|chachi|चाची|आंटी"),
)
internal val ONE_PERSON = words(
    "someone|somebody|he|she|him|her|patient|man|woman|child|baby|boy|girl|aadmi|aurat|mahila|bachcha|bachche|bachchi|buzurg" +
        "|ladka|ladki|mujhe|mujhko|i|im|me|मुझे|मैं|आदमी|औरत|महिला|बच्चा|बच्चे|बच्ची|बुजुर्ग|मरीज|लड़का|लड़की",
)
internal val AND = words("and|aur|plus|और|एंड")
internal val OR = words("or|nor|ya|या")
internal val ALL = words("all|everyone|sab|sabko|sabhi|सब|सबको|सभी")

/** Words after a number that show it does not count people. */
internal val UNITS = words(
    "din|dino|ghante|ghanta|minute|minutes|hours|hour|days|day|saal|sal|years|year|mahine|mahina|months|month|week|weeks" +
        "|hafte|baje|km|kilometre|metre|meter|दिन|दिनों|घंटे|घंटा|मिनट|साल|वर्ष|महीने|महीना|हफ्ते|बजे",
)
internal val YEARS = words("saal|sal|years|year|yr|yrs|साल|वर्ष")
internal val MONTHS = words("mahine|mahina|months|month|महीने|महीना")
internal val AGED = words("ka|ki|ke|old|का|की|के")

/** "Not" words that come before what they cancel. */
internal val NOT_BEFORE = words("no|not|nobody|noone|none|without|never|isnt|arent|wasnt|werent|nothing|neither")

/** "Not" words that come after what they cancel, as in "koi fasa nahi". */
internal val NOT_AFTER = words("nahi|nahin|nhi|nai|नहीं|नही")

/** The verb that ends a Hindi clause, so a later "nahi" belongs to something else. */
internal val CLAUSE_END = words("hai|hain|he|hei|है|हैं|but|lekin|magar|लेकिन|मगर|and|aur|और")

/** "No, we are trapped" and "not sure if he is hurt" do not cancel what follows. */
internal val NOT_BLOCKERS = words("we|i|im|he|she|they|my|our|there|sure|if|know|only|just|but|please|because")
