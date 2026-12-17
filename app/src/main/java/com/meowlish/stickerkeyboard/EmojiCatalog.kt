package com.meowlish.stickerkeyboard

/**
 * Bộ biểu cảm mặc định kiểu Gboard (v2.8): emoji hệ thống Unicode
 * phân loại theo danh mục (gần đây / mặt cười & cảm xúc / người /
 * động vật & thiên nhiên / ăn uống / hoạt động / du lịch & địa
 * điểm / đồ vật / biểu tượng / cờ), ấn vào chèn thật vào ô nhập.
 * Ấn một biểu cảm còn gợi ý sticker đóng gói liên quan (lọc theo
 * từ khóa trong tên file pack28_<nhóm>_<tên>) + GIF/sticker KLIPY
 * theo truy vấn biểu cảm khi có key. Logic thuần, test độc lập.
 */
object EmojiCatalog {

    data class Category(
        val id: String,
        val icon: String,
        val label: String,
        val emojis: List<String>,
    )

    private fun list(s: String): List<String> =
        s.trim().split(" ").filter { it.isNotEmpty() }.distinct()

    val CATEGORIES: List<Category> = listOf(
        Category(
            "recent", "🕐", "Biểu tượng cảm xúc gần đây", emptyList(),
        ),
        Category(
            "smileys", "😀", "Mặt cười và biểu tượng cảm xúc",
            list(
                "😀 😃 😄 😁 😆 😅 🤣 😂 🙂 🙃 🫠 😉 😊 😇 🥰 😍 🤩 😘 😗 " +
                    "😚 😙 🥲 😋 😛 😜 🤪 😝 🤑 🤗 🤭 🫢 🫣 🤫 🤔 🫡 🤐 " +
                    "🤨 😐 😑 😶 🫥 😶‍🌫️ 😏 😒 🙄 😬 😮‍💨 🤥 🫨 🙂‍↔️ 🙂‍↕️ " +
                    "😌 😔 😪 🤤 😴 😷 🤒 🤕 🤢 🤮 🤧 🥵 🥶 🥴 😵 😵‍💫 🤯 " +
                    "🤠 🥳 🥸 😎 🤓 🧐 😕 🫤 😟 🙁 ☹️ 😮 😯 😲 😳 🥺 🥹 " +
                    "😦 😧 😨 😰 😥 😢 😭 😱 😖 😣 😞 😓 😩 😫 🥱 😤 😡 " +
                    "😠 🤬 😈 👿 💀 ☠️ 💩 🤡 👹 👺 👻 👽 👾 🤖 😺 😸 😹 " +
                    "😻 😼 😽 🙀 😿 😾",
            ),
        ),
        Category(
            "people", "🧑", "Người",
            list(
                "👋 🤚 🖐️ ✋ 🖖 🫱 🫲 🫳 🫴 👌 🤌 🤏 ✌️ 🤞 🫰 🤟 🤘 🤙 " +
                    "👈 👉 👆 🖕 👇 ☝️ 🫵 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 🫶 👐 " +
                    "🤲 🤝 🙏 ✍️ 💅 🤳 💪 🦾 🦿 🦵 🦶 👂 🦻 👃 🧠 🫀 🫁 " +
                    "🦷 🦴 👀 👁️ 👅 👄 🫦 👶 🧒 👦 👧 🧑 👱 👨 🧔 👩 🧓 " +
                    "👴 👵 🙍 🙎 🙅 🙆 💁 🙋 🧏 🙇 🤦 🤷 👮 🕵️ 💂 🥷 👷 " +
                    "🫅 🤴 👸 👳 👲 🧕 🤵 👰 🤰 🤱 👼 🎅 🤶 🦸 🦹 🧙 🧚 " +
                    "🧛 🧜 🧝 🧞 🧟 🧌 💆 💇 🚶 🧍 🧎 🏃 💃 🕺 🕴️ 👯 " +
                    "🧖 🧗 🤺 🏇 ⛷️ 🏂 🏌️ 🏄 🚣 🏊 ⛹️ 🏋️ 🚴 🚵 🤸 🤼 " +
                    "🤽 🤾 🤹 🧘 🛀 🛌 👭 👫 👬 💏 💑 👪 🗣️ 👤 👥 🫂",
            ),
        ),
        Category(
            "animals", "🐶", "Động vật và thiên nhiên",
            list(
                "🐶 🐱 🐭 🐹 🐰 🦊 🦝 🐻 🐼 🐻‍❄️ 🐨 🐯 🦁 🐮 🐷 🐽 " +
                    "🐸 🐵 🙈 🙉 🙊 🐒 🐔 🐧 🐦 🐤 🐣 🐥 🦆 🦅 🦉 🦇 " +
                    "🐺 🐗 🐴 🦄 🐝 🪱 🐛 🦋 🐌 🐞 🐜 🪰 🪲 🪳 🦟 🦗 " +
                    "🕷️ 🕸️ 🦂 🐢 🐍 🦎 🦖 🦕 🐙 🦑 🦐 🦞 🦀 🐡 🐠 🐟 " +
                    "🐬 🐳 🐋 🦈 🐊 🐅 🐆 🦓 🦍 🦧 🐘 🦛 🦏 🐪 🐫 🦒 " +
                    "🦘 🦬 🐃 🐂 🐄 🐎 🐖 🐏 🐑 🦙 🐐 🦌 🐕 🐩 🦮 🐕‍🦺 " +
                    "🐈 🐈‍⬛ 🪶 🐓 🦃 🦤 🦚 🦜 🦢 🦩 🕊️ 🐇 🦝 🦨 🦡 " +
                    "🦦 🦥 🐁 🐀 🐿️ 🦔 🌵 🎄 🌲 🌳 🌴 🪵 🌱 🌿 ☘️ 🍀 " +
                    "🎍 🪴 🎋 🍃 🍂 🍁 🍄 🌾 💐 🌷 🌹 🥀 🌺 🌸 🌼 🌻 " +
                    "🌞 🌝 🌛 🌜 🌚 🌕 🌖 🌗 🌘 🌑 🌒 🌓 🌔 🌙 🌎 🌍 🌏 " +
                    "🪐 💫 ⭐ 🌟 ✨ ⚡ ☄️ 💥 🔥 🌪️ 🌈 ☀️ 🌤️ ⛅ 🌥️ ☁️ " +
                    "🌦️ 🌧️ ⛈️ 🌩️ 🌨️ ❄️ ☃️ ⛄ 🌬️ 💨 💧 💦 ☔ ☂️ 🌊 🌫️",
            ),
        ),
        Category(
            "food", "🍔", "Ăn uống",
            list(
                "🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🫐 🍈 🍒 🍑 🥭 🍍 🥥 " +
                    "🥝 🍅 🍆 🥑 🥦 🥬 🥒 🌶️ 🫑 🌽 🥕 🫒 🧄 🧅 🥔 🍠 " +
                    "🫘 🥐 🥯 🍞 🥖 🥨 🧀 🥚 🍳 🧈 🥞 🧇 🥓 🥩 🍗 🍖 " +
                    "🦴 🌭 🍔 🍟 🍕 🫓 🥪 🥙 🧆 🌮 🌯 🫔 🥗 🥘 🫕 🥫 " +
                    "🍝 🍜 🍲 🍛 🍣 🍱 🥟 🦪 🍤 🍙 🍚 🍘 🍥 🥠 🥮 🍢 " +
                    "🍡 🍧 🍨 🍦 🥧 🧁 🍰 🎂 🍮 🍭 🍬 🍫 🍿 🍩 🍪 🌰 " +
                    "🥜 🍯 🥛 🍼 🫖 ☕ 🍵 🧃 🥤 🧋 🍶 🍺 🍻 🥂 🍷 🥃 " +
                    "🍸 🍹 🧉 🍾 🧊 🥄 🍴 🍽️ 🥣 🥡 🥢 🧂",
            ),
        ),
        Category(
            "activities", "⚽", "Hoạt động",
            list(
                "⚽ 🏀 🏈 ⚾ 🥎 🎾 🏐 🏉 🥏 🎱 🪀 🏓 🏸 🏒 🏑 🥍 " +
                    "🏏 🪃 🥅 ⛳ 🪁 🏹 🎣 🤿 🥊 🥋 🎽 🛹 🛼 🛷 ⛸️ 🥌 " +
                    "🎿 ⛷️ 🏂 🪂 🏋️ 🤼 🤸 ⛹️ 🤾 🏌️ 🏇 🧘 🏄 🏊 🤽 🚣 " +
                    "🧗 🚵 🚴 🏆 🥇 🥈 🥉 🏅 🎖️ 🏵️ 🎗️ 🎫 🎟️ 🎪 🤹 🎭 " +
                    "🩰 🎨 🎬 🎤 🎧 🎼 🎹 🥁 🪘 🎷 🎺 🪗 🎸 🪕 🎻 🎲 ♟️ " +
                    "🎯 🎳 🎮 🎰 🧩",
            ),
        ),
        Category(
            "travel", "🚗", "Du lịch và địa điểm",
            list(
                "🚗 🚕 🚙 🚌 🚎 🏎️ 🚓 🚑 🚒 🚐 🛻 🚚 🚛 🚜 🏍️ 🛵 🚲 " +
                    "🛴 🛹 🛼 🚏 🛣️ 🛤️ 🛢️ ⛽ 🚨 🚥 🚦 🛑 🚧 ⚓ ⛵ 🛶 🚤 " +
                    "🛳️ ⛴️ 🛥️ 🚢 ✈️ 🛩️ 🛫 🛬 🪂 💺 🚁 🚟 🚠 🚡 🛰️ 🚀 " +
                    "🛸 🛎️ 🧳 ⌛ ⏳ ⌚ ⏰ ⏱️ ⏲️ 🕰️ 🕛 🕧 🕐 🕜 🕑 🕝 " +
                    "🕒 🕞 🕓 🕟 🕔 🕠 🕕 🕡 🕖 🕢 🕗 🕣 🕘 🕤 🕙 🕥 " +
                    "🕚 🕦 🌑 🌒 🌓 🌔 🌕 🌖 🌗 🌘 🌙 🌚 🌛 🌜 🌡️ ☀️ 🌝 " +
                    "🌞 🪐 ⭐ 🌟 🌠 🌌 ☁️ ⛅ ⛈️ 🌤️ 🌥️ 🌦️ 🌧️ 🌨️ 🌩️ 🌪️ " +
                    "🌫️ 🌬️ 🌀 🌈 🌂 ☂️ ☔ ⛱️ ⚡ ❄️ ☃️ ⛄ ☄️ 🔥 💧 🌊 " +
                    "🎃 🎄 🎆 🎇 🧨 ✨ 🎈 🎉 🎊 🎋 🎍 🎎 🎏 🎐 🧧 🎀 🎁 " +
                    "🎗️ 🎟️ 🎫 🎖️ 🏆 🏅 🥇 🥈 🥉 ⚽ 🏀 🏈 🏠 🏡 🏘️ 🏚️ " +
                    "🏗️ 🏭 🏢 🏬 🏣 🏤 🏥 🏦 🏨 🏩 🏪 🏫 🏩 💒 🏛️ ⛪ 🕌 " +
                    "🕍 🛕 🕋 ⛲ ⛺ 🌁 🌃 🏙️ 🌄 🌅 🌆 🌇 🌉 ♨️ 🎠 🛝 🎡 " +
                    "🎢 💈 🎪 🎭 🖼️ 🎨 🧵 🪡 🧶",
            ),
        ),
        Category(
            "objects", "💡", "Đồ vật",
            list(
                "⌚ 📱 📲 💻 ⌨️ 🖥️ 🖨️ 🖱️ 🖲️ 🕹️ 🗜️ 💽 💾 💿 📀 📼 " +
                    "📷 📸 📹 🎥 📽️ 🎞️ 📞 ☎️ 📟 📠 📺 📻 🎙️ 🎚️ 🎛️ 🧭 ⏱️ " +
                    "⏲️ ⏰ 🕰️ ⌛ ⏳ 📡 🔋 🪫 🔌 💡 🔦 🕯️ 🪔 🧯 🛢️ 💸 💵 " +
                    "💴 💶 💷 🪙 💰 💳 💎 ⚖️ 🪜 🧰 🔧 🔨 ⚒️ 🛠️ ⛏️ 🪚 🔩 " +
                    "⚙️ 🪤 🧱 ⛓️ 🧲 🔫 💣 🧨 🪓 🔪 🗡️ ⚔️ 🛡️ 🚬 ⚰️ 🪦 " +
                    "⚱️ 🏺 🔮 📿 🧿 💈 ⚗️ 🔭 🔬 🕳️ 🩹 🩺 💊 💉 🩸 🧬 🦠 " +
                    "🧫 🧪 🌡️ 🧹 🪠 🧺 🧻 🚽 🚰 🚿 🛁 🛀 🧼 🪥 🪒 🧽 " +
                    "🧴 🛎️ 🔑 🗝️ 🚪 🪑 🛋️ 🛏️ 🛌 🧸 🪆 🖼️ 🪞 🪟 🛍️ 🛒 " +
                    "🎁 🎈 🎏 🎀 🪄 🪅 🎊 🎉 🎎 🏮 🎐 🧧 ✉️ 📩 📨 📧 💌 " +
                    "📥 📤 📦 🏷️ 🪧 📪 📫 📬 📭 📮 📯 📜 📃 📄 📑 🧾 📊 " +
                    "📈 📉 🗒️ 🗓️ 📆 📅 🗑️ 📇 🗃️ 🗳️ 🗄️ 📋 📁 📂 🗂️ 🗞️ " +
                    "📰 📓 📔 📒 📕 📗 📘 📙 📚 📖 🔖 🧷 🔗 📎 🖇️ 📐 📏 " +
                    "🧮 📌 📍 ✂️ 🖊️ 🖋️ ✒️ 🖌️ 🖍️ 📝 ✏️ 🔍 🔎 🔏 🔐 🔒 🔓",
            ),
        ),
        Category(
            "symbols", "❤️", "Biểu tượng",
            list(
                "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❣️ 💕 💞 💓 💗 💖 💘 " +
                    "💝 💟 ☮️ ✝️ ☪️ 🕉️ ☸️ ✡️ 🔯 🕎 ☯️ ☦️ 🛐 ⛎ ♈ ♉ " +
                    "♊ ♋ ♌ ♍ ♎ ♏ ♐ ♑ ♒ ♓ 🆔 ⚛️ 🉑 ☢️ ☣️ 📴 📳 🈶 " +
                    "🈚 🈸 🈺 🈷️ ✴️ 🆚 💮 🉐 ㊙️ ㊗️ 🈴 🈵 🈹 🈲 🅰️ 🅱️ " +
                    "🆎 🆑 🅾️ 🆘 ❌ ⭕ 🛑 ⛔ 📛 🚫 💯 💢 ♨️ 🚷 🚯 🚳 🚱 " +
                    "🔞 📵 🚭 ❗ ❕ ❓ ❔ ‼️ ⁉️ 🔅 🔆 〽️ ⚠️ 🚸 🔱 ⚜️ " +
                    "🔰 ♻️ ✅ 🈯 💹 ❇️ ✳️ ❎ 🌐 💠 Ⓜ️ 🌀 💤 🏧 🚾 ♿ " +
                    "🅿️ 🈳 🈂️ 🛂 🛃 🛄 🛅 🚹 🚺 🚼 ⚧️ 🚻 🚮 🎦 📶 🈁 " +
                    "🔣 ℹ️ 🔤 🔡 🔠 🆖 🆗 🆙 🆒 🆕 🆓 0️⃣ 1️⃣ 2️⃣ 3️⃣ 4️⃣ " +
                    "5️⃣ 6️⃣ 7️⃣ 8️⃣ 9️⃣ 🔟 🔢 #️⃣ *️⃣ ⏏️ ▶️ ⏸️ ⏯️ ⏹️ ⏺️ " +
                    "⏭️ ⏮️ ⏩ ⏪ ⏫ ⏬ ◀️ 🔼 🔽 ➡️ ⬅️ ⬆️ ⬇️ ↗️ ↘️ ↙️ " +
                    "↖️ ↕️ ↔️ ↪️ ↩️ ⤴️ ⤵️ 🔀 🔁 🔂 🔄 🔃 🎵 🎶 ➕ ➖ " +
                    "➗ ✖️ ♾️ 💲 💱 ™️ ©️ ®️ 〰️ ➰ ➿ 🔚 🔙 🔛 🔝 🔜 〽️",
            ),
        ),
        Category(
            "flags", "🏳️", "Cờ",
            list(
                "🏁 🚩 🎌 🏴 🏳️ 🏳️‍🌈 🏳️‍⚧️ 🏴‍☠️ 🇻🇳 🇺🇸 🇬🇧 🇯🇵 🇰🇷 " +
                    "🇨🇳 🇹🇭 🇸🇬 🇲🇾 🇮🇩 🇵🇭 🇮🇳 🇦🇺 🇨🇦 🇫🇷 🇩🇪 🇮🇹 🇪🇸 " +
                    "🇵🇹 🇳🇱 🇧🇪 🇨🇭 🇦🇹 🇸🇪 🇳🇴 🇩🇰 🇫🇮 🇮🇪 🇵🇱 🇨🇿 🇭🇺 " +
                    "🇬🇷 🇹🇷 🇷🇺 🇺🇦 🇧🇷 🇦🇷 🇲🇽 🇨🇱 🇨🇴 🇵🇪 🇿🇦 🇪🇬 🇳🇬 " +
                    "🇰🇪 🇲🇦 🇸🇦 🇦🇪 🇶🇦 🇰🇼 🇮🇱 🇮🇷 🇮🇶 🇵🇰 🇧🇩 🇱🇰 🇳🇵 " +
                    "🇲🇲 🇰🇭 🇱🇦 🇧🇳 🇭🇰 🇹🇼 🇲🇴 🇳🇿",
            ),
        ),
    )

    fun category(id: String): Category =
        CATEGORIES.firstOrNull { it.id == id } ?: CATEGORIES[1]

    // --- Gần đây (lưu thật ở SharedPreferences, tối đa 48) ---
    const val RECENT_MAX = 48
    private const val SEP = "\n"

    fun parseRecent(raw: String?): List<String> =
        raw?.split(SEP)?.filter { it.isNotBlank() }?.take(RECENT_MAX)
            ?: emptyList()

    fun serializeRecent(recent: List<String>): String =
        recent.take(RECENT_MAX).joinToString(SEP)

    fun addRecent(recent: List<String>, emoji: String): List<String> =
        (listOf(emoji) + recent.filter { it != emoji }).take(RECENT_MAX)

    // --- Gợi ý sticker/GIF theo biểu cảm ---
    // Nhóm emoji -> (từ khóa tên file sticker đóng gói, truy vấn KLIPY)
    private val GROUPS: List<Triple<Set<String>, List<String>, String>> =
        listOf(
            Triple(
                setOf("😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂",
                    "😹", "🤭", "😋", "😛", "😜", "🤪", "😝"),
                listOf("cuoi", "he", "chu_haha", "chu_ha"),
                "laughing funny",
            ),
            Triple(
                setOf("😢", "😭", "🥺", "🥹", "😿", "😞", "😔", "😪",
                    "😓", "😩", "😫", "🙁", "☹️", "😟"),
                listOf("khoc", "buon", "chan"),
                "crying sad",
            ),
            Triple(
                setOf("😡", "😠", "🤬", "😤", "💢", "😾"),
                listOf("gian", "dien", "cai"),
                "angry mad",
            ),
            Triple(
                setOf("🥰", "😍", "🤩", "😘", "😻", "❤️", "🧡", "💛",
                    "💚", "💙", "💜", "💕", "💞", "💓", "💗", "💖",
                    "💘", "💝", "🫶"),
                listOf("yeu", "tim", "om", "hon", "nguoiyeu"),
                "love heart cute",
            ),
            Triple(
                setOf("😮", "😯", "😲", "😳", "😱", "🙀", "🤯"),
                listOf("soc", "omg", "mat-to", "ua"),
                "surprised shocked",
            ),
            Triple(
                setOf("😴", "🥱", "😪", "💤"),
                listOf("ngu", "met"),
                "sleepy tired",
            ),
            Triple(
                setOf("🤔", "🧐", "🤨"),
                listOf("nghi", "hoi"),
                "thinking hmm",
            ),
            Triple(
                setOf("😎", "🤠", "🥸"),
                listOf("ngau", "khoe"),
                "cool sunglasses",
            ),
            Triple(
                setOf("🐱", "😺", "😸", "🐈", "🐈‍⬛"),
                listOf("meo", "mochi"),
                "cat cute",
            ),
            Triple(
                setOf("🐶", "🐕", "🐩", "🦮"),
                listOf("doge", "cheems", "corgi", "cho"),
                "dog meme",
            ),
            Triple(
                setOf("🐸"),
                listOf("pepe", "ech", "apu"),
                "pepe frog meme",
            ),
            Triple(
                setOf("🍔", "🍕", "🍜", "🍣", "🍰", "🎂", "🧋", "☕",
                    "🍵", "🍺", "🍻"),
                listOf("anuong", "cafe", "tra-sua", "an-mi", "sinh-nhat"),
                "food yummy",
            ),
            Triple(
                setOf("🎂", "🎉", "🎊", "🥳", "🎁"),
                listOf("sinh-nhat", "chucmung", "chuc"),
                "birthday party",
            ),
            Triple(
                setOf("💻", "⌨️", "🖥️", "📱"),
                listOf("code", "dilam", "lam-viec", "deadline"),
                "working computer",
            ),
            Triple(
                setOf("🎮", "🕹️", "⚽", "🏀"),
                listOf("choi-game", "hoatdong"),
                "gaming playing",
            ),
            Triple(
                setOf("💰", "💸", "💵", "🤑", "💎"),
                listOf("giau", "luong", "li-xi", "xin-via"),
                "money rich",
            ),
            Triple(
                setOf("👍", "👏", "🙌", "💪", "🔥", "✨", "⭐", "🌟"),
                listOf("like", "vo-tay", "ok", "chot", "dinh-noc"),
                "thumbs up great",
            ),
            Triple(
                setOf("👋", "🙏", "🤗"),
                listOf("chao", "xin", "om"),
                "hello wave",
            ),
            Triple(
                setOf("🤡"),
                listOf("he", "cuoi"),
                "clown funny",
            ),
            Triple(
                setOf("😷", "🤒", "🤕", "🤢", "🤮", "🤧"),
                listOf("khau-trang", "bac-si", "met"),
                "sick ill",
            ),
        )

    /** Từ khóa lọc sticker đóng gói cho 1 emoji (rỗng = theo danh mục). */
    fun stickerKeywords(emoji: String): List<String> =
        GROUPS.firstOrNull { emoji in it.first }?.second
            ?: categoryKeywords(emoji)

    /** Truy vấn KLIPY cho 1 emoji. */
    fun klipyQuery(emoji: String): String =
        GROUPS.firstOrNull { emoji in it.first }?.third
            ?: when (categoryOf(emoji)) {
                "animals" -> "cute animal"
                "food" -> "food yummy"
                "activities" -> "playing fun"
                "travel" -> "travel"
                "people" -> "person gesture"
                "flags" -> "flag"
                "objects" -> "object"
                "symbols" -> "heart symbol"
                else -> "funny reaction"
            }

    fun categoryOf(emoji: String): String =
        CATEGORIES.firstOrNull { emoji in it.emojis }?.id ?: "smileys"

    private fun categoryKeywords(emoji: String): List<String> =
        when (categoryOf(emoji)) {
            "animals" -> listOf("dethuong", "meo", "mochi", "doge", "capybara")
            "food" -> listOf("anuong", "cafe")
            "activities" -> listOf("cuoi", "choi-game", "hat", "chucmung")
            "people" -> listOf("chao", "yeu", "dudu", "om")
            "travel" -> listOf("cuoi", "selfie", "chao")
            "objects" -> listOf("dilam", "code")
            "symbols" -> listOf("tim", "yeu", "chu")
            "flags" -> listOf("chucmung", "sinh-nhat")
            else -> listOf("cuoi", "meme", "he")
        }

    /** Tên file sticker có khớp biểu cảm này không (cả đóng gói
     *  pack30_ lẫn bộ tải thêm packdl_). */
    fun matchesSticker(fileName: String, emoji: String): Boolean {
        val name = fileName.lowercase()
        return stickerKeywords(emoji).any { it in name }
    }

    /**
     * Trộn xen kẽ gợi ý sticker theo emoji giữa bộ tải thêm và bộ
     * đóng gói trước khi cắt [limit] ô (audit v3.0 F1): danh sách
     * tab Sticker xếp 852 đóng gói trước nên lọc rồi take(24) thì
     * đóng gói chiếm hết 24 ô, không sticker bộ đã tải nào lọt gợi ý ở
     * mọi biểu cảm. Xen kẽ 1 tải thêm : 1 đóng gói (tải thêm trước
     * để bộ mới tải hiện ngay đầu dải), nguồn nào hết trước thì
     * nguồn còn lại lấp đầy; không có bộ tải thêm thì giữ nguyên
     * thứ tự đóng gói như cũ. Thứ tự trong từng nguồn giữ nguyên.
     */
    fun <T> interleaveSuggestions(
        matched: List<T>,
        limit: Int = 24,
        isDownloaded: (T) -> Boolean,
    ): List<T> {
        if (limit <= 0) return emptyList()
        val downloaded = matched.filter(isDownloaded)
        val bundled = matched.filterNot(isDownloaded)
        val out = ArrayList<T>(minOf(limit, matched.size))
        var i = 0
        while (out.size < limit &&
            (i < downloaded.size || i < bundled.size)
        ) {
            if (i < downloaded.size) out.add(downloaded[i])
            if (out.size < limit && i < bundled.size) {
                out.add(bundled[i])
            }
            i++
        }
        return out
    }
}
