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
    // Nhóm emoji -> (biểu cảm sticker pack30_/packdl_ theo thứ tự
    // liên quan, truy vấn KLIPY). Rà toàn bộ emoji v3.9 sau ảnh
    // user 23:11 18/12: 😋 ăn ngon từng nằm nhóm cười nên dải gợi
    // ý toàn sticker cười, trong khi Zalo gợi ý đúng ăn uống.
    // Nay 😋/🤤 và mọi emoji ăn uống -> anuong + "yummy delicious
    // food"; từng nhóm mặt cười/người/thú/ăn uống/hoạt động/du
    // lịch/đồ vật/biểu tượng/cờ đều ánh xạ theo nghĩa thật, không
    // rơi về cười chung chung. Biểu cảm phải là 1 trong 14 nhóm
    // thật của bộ đóng gói/tải thêm (cuoi/dethuong/yeu/buon/gian/
    // soc/ngu/nghi/ngau/chao/anuong/dilam/chucmung/chu).
    private val GROUPS: List<Triple<Set<String>, List<String>, String>> =
        listOf(
            // --- Mặt cười & cảm xúc ---
            Triple(
                setOf("😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂",
                    "😹", "🤭", "🫢"),
                listOf("cuoi"),
                "laughing funny",
            ),
            Triple(
                setOf("🙂", "🙃", "😊", "😌", "🫠", "😺", "😸"),
                listOf("dethuong", "cuoi"),
                "happy smile cute",
            ),
            Triple(
                setOf("😉", "😏", "😼"),
                listOf("cuoi", "ngau"),
                "winking smirk playful",
            ),
            Triple(
                setOf("😇", "👼"),
                listOf("dethuong", "yeu"),
                "angel innocent cute",
            ),
            Triple(
                setOf("🥰", "😍", "🤩", "😘", "😗", "😚", "😙", "😻",
                    "😽", "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤",
                    "🤍", "🤎", "❣️", "💕", "💞", "💓", "💗", "💖",
                    "💘", "💝", "💟", "🫶", "🫰"),
                listOf("yeu", "dethuong"),
                "love heart cute",
            ),
            Triple(
                setOf("💔"),
                listOf("buon", "yeu"),
                "broken heart sad",
            ),
            Triple(
                setOf("🥲", "😢", "😭", "🥺", "🥹", "😿", "😞",
                    "😔", "😓", "🙁", "☹️", "😟", "😕", "🫤"),
                listOf("buon"),
                "crying sad",
            ),
            Triple(
                setOf("😋", "🤤"),
                listOf("anuong"),
                "yummy delicious food",
            ),
            Triple(
                setOf("😛", "😜", "🤪", "😝"),
                listOf("cuoi"),
                "playful tongue silly",
            ),
            Triple(
                setOf("🤑", "💰", "💸", "💵", "💴", "💶", "💷", "🪙",
                    "💳", "💎", "💲", "💱"),
                listOf("chucmung", "dilam"),
                "money rich",
            ),
            Triple(
                setOf("🤗", "🫂"),
                listOf("yeu", "chao"),
                "hug warm",
            ),
            Triple(
                setOf("🫣", "😳"),
                listOf("soc", "dethuong"),
                "shy embarrassed peeking",
            ),
            Triple(
                setOf("🤫", "🤐"),
                listOf("nghi", "chu"),
                "shh secret quiet",
            ),
            Triple(
                setOf("🤔", "🧐", "🤨", "🦉", "🧠"),
                listOf("nghi"),
                "thinking hmm",
            ),
            Triple(
                setOf("🫡"),
                listOf("chao", "ngau"),
                "salute respect",
            ),
            Triple(
                setOf("😐", "😑", "😶", "🫥", "😶‍🌫️"),
                listOf("nghi"),
                "expressionless blank stare",
            ),
            Triple(
                setOf("😒", "🙄", "🙎"),
                listOf("gian", "nghi"),
                "unamused eye roll",
            ),
            Triple(
                setOf("😬"),
                listOf("soc", "nghi"),
                "grimace awkward",
            ),
            Triple(
                setOf("😮‍💨", "😩", "😫", "🥱"),
                listOf("ngu", "buon"),
                "sigh tired exhausted",
            ),
            Triple(
                setOf("🤥"),
                listOf("nghi", "cuoi"),
                "lying pinocchio",
            ),
            Triple(
                setOf("🫨", "😵", "😵‍💫", "🤯"),
                listOf("soc"),
                "dizzy shocked mind blown",
            ),
            Triple(
                setOf("🙂‍↔️", "🙅"),
                listOf("gian", "nghi"),
                "shaking head no refusal",
            ),
            Triple(
                setOf("🙂‍↕️", "🙆"),
                listOf("chao"),
                "nodding yes ok",
            ),
            Triple(
                setOf("😴", "😪", "💤", "🛌", "🛏️"),
                listOf("ngu"),
                "sleepy tired",
            ),
            Triple(
                setOf("😷", "🤒", "🤕", "🤢", "🤮", "🤧", "🩹",
                    "🩺", "💊", "💉", "🩸"),
                listOf("ngu", "buon"),
                "sick ill doctor",
            ),
            Triple(
                setOf("🥵"),
                listOf("soc", "ngu"),
                "hot sweating",
            ),
            Triple(
                setOf("🥶", "❄️", "☃️", "⛄"),
                listOf("soc", "dethuong"),
                "freezing cold snowman",
            ),
            Triple(
                setOf("🥴"),
                listOf("cuoi", "ngu"),
                "drunk woozy",
            ),
            Triple(
                setOf("🤠", "🥸", "😎", "💅", "🚬"),
                listOf("ngau", "cuoi"),
                "cool sunglasses sassy",
            ),
            Triple(
                setOf("🥳", "🎉", "🎊", "🎈", "🪅"),
                listOf("chucmung", "cuoi"),
                "party celebration",
            ),
            Triple(
                setOf("🤓"),
                listOf("dilam", "nghi"),
                "nerd studying",
            ),
            Triple(
                setOf("😮", "😯", "😲", "😱", "🙀", "😦", "😧",
                    "😨", "😰", "😥"),
                listOf("soc", "buon"),
                "surprised shocked scared",
            ),
            Triple(
                setOf("😖", "😣"),
                listOf("buon", "gian"),
                "frustrated struggling",
            ),
            Triple(
                setOf("😤", "💪", "🦾"),
                listOf("ngau", "gian"),
                "determined strong muscle",
            ),
            Triple(
                setOf("😡", "😠", "🤬", "😾", "👿", "💢", "🖕"),
                listOf("gian"),
                "angry mad",
            ),
            Triple(
                setOf("😈", "👹", "👺"),
                listOf("ngau", "gian"),
                "devil mischievous",
            ),
            Triple(
                setOf("💀", "☠️", "⚰️", "🪦", "⚱️"),
                listOf("cuoi", "soc"),
                "dead skull meme",
            ),
            Triple(
                setOf("💩", "🤡", "🚽"),
                listOf("cuoi"),
                "funny poop clown toilet",
            ),
            Triple(
                setOf("👻", "🎃"),
                listOf("soc", "dethuong"),
                "ghost halloween cute",
            ),
            Triple(
                setOf("👽", "👾", "🤖", "🛸"),
                listOf("soc", "dethuong"),
                "alien robot ufo cute",
            ),
            // --- Người & cử chỉ ---
            Triple(
                setOf("👋", "🤚", "🖐️", "✋", "🖖", "🫱", "🫲",
                    "🫳", "🫴", "🙋", "🙇", "🤝"),
                listOf("chao"),
                "hello wave hand",
            ),
            Triple(
                setOf("👌", "👍", "👏", "🙌", "👐", "🤲", "✌️",
                    "🤞", "🤟", "🤘", "🤙"),
                listOf("chao", "chucmung"),
                "thumbs up ok clap peace",
            ),
            Triple(
                setOf("👎"),
                listOf("buon", "gian"),
                "thumbs down dislike",
            ),
            Triple(
                setOf("✊", "👊", "🤛", "🤜"),
                listOf("ngau"),
                "fist bump power",
            ),
            Triple(
                setOf("🤌", "🤏"),
                listOf("cuoi", "dethuong"),
                "pinched fingers small",
            ),
            Triple(
                setOf("👈", "👉", "👆", "👇", "☝️", "🫵"),
                listOf("nghi", "chu"),
                "pointing finger",
            ),
            Triple(
                setOf("🙏"),
                listOf("chao", "yeu"),
                "thank you please pray",
            ),
            Triple(
                setOf("✍️", "📝", "✏️", "🖊️", "🖋️", "✒️", "🖌️",
                    "🖍️"),
                listOf("dilam"),
                "writing studying",
            ),
            Triple(
                setOf("🤳", "📷", "📸"),
                listOf("dethuong", "ngau"),
                "selfie camera",
            ),
            Triple(
                setOf("🦿", "🦵", "🦶", "👂", "🦻", "👃", "🫀",
                    "🫁", "🦷", "👅", "👄", "🫦"),
                listOf("dethuong"),
                "body part cute",
            ),
            Triple(
                setOf("👀", "👁️"),
                listOf("soc", "nghi"),
                "eyes looking watching",
            ),
            Triple(
                setOf("👶", "🧒", "👦", "👧", "🧑", "👱", "👨",
                    "🧔", "👩", "🧓", "👴", "👵", "🧸", "🪆"),
                listOf("dethuong"),
                "cute person baby",
            ),
            Triple(
                setOf("🙍"),
                listOf("buon"),
                "frowning person sad",
            ),
            Triple(
                setOf("💁"),
                listOf("ngau", "dethuong"),
                "sassy hair flip",
            ),
            Triple(
                setOf("🧏", "🤦", "🤷"),
                listOf("nghi"),
                "facepalm shrug confused",
            ),
            Triple(
                setOf("👮", "🕵️", "💂", "🥷", "👷", "👳", "👲",
                    "🧕"),
                listOf("dilam", "ngau"),
                "worker profession uniform",
            ),
            Triple(
                setOf("🫅", "🤴", "👸", "🦸", "🦹"),
                listOf("ngau", "chucmung"),
                "royal superhero",
            ),
            Triple(
                setOf("🤵", "👰", "💒", "💏", "💑"),
                listOf("yeu", "chucmung"),
                "wedding couple love",
            ),
            Triple(
                setOf("🤰", "🤱", "👪", "👭", "👫", "👬"),
                listOf("yeu", "dethuong"),
                "family baby love",
            ),
            Triple(
                setOf("🎅", "🤶", "🎄"),
                listOf("chucmung", "dethuong"),
                "christmas santa",
            ),
            Triple(
                setOf("🧙", "🧚", "🧛", "🧜", "🧝", "🧞", "🧟",
                    "🧌", "🔮", "📿", "🧿", "🪄"),
                listOf("soc", "dethuong"),
                "fantasy magic wizard",
            ),
            Triple(
                setOf("💆", "🧖", "🧘", "🛀"),
                listOf("ngu", "dethuong"),
                "relax massage yoga bath",
            ),
            Triple(
                setOf("💇"),
                listOf("dethuong", "ngau"),
                "haircut salon",
            ),
            Triple(
                setOf("🚶", "🧍", "🧎", "🏃", "🧗"),
                listOf("cuoi", "ngau"),
                "walking running climbing",
            ),
            Triple(
                setOf("💃", "🕺", "🕴️", "👯", "🩰"),
                listOf("cuoi", "dethuong"),
                "dancing party",
            ),
            Triple(
                setOf("🤺", "🏇", "⛷️", "🏂", "🏌️", "🏄", "🚣",
                    "🏊", "⛹️", "🏋️", "🚴", "🚵", "🤸", "🤼",
                    "🤽", "🤾", "🤹"),
                listOf("ngau", "cuoi"),
                "sports exercise",
            ),
            Triple(
                setOf("🗣️", "👤", "👥"),
                listOf("chu", "nghi"),
                "speaking person silhouette",
            ),
            // --- Động vật & thiên nhiên ---
            Triple(
                setOf("🐱", "🐈", "🐈‍⬛"),
                listOf("dethuong", "cuoi"),
                "cat cute",
            ),
            Triple(
                setOf("🐶", "🐕", "🐩", "🦮", "🐕‍🦺"),
                listOf("dethuong", "cuoi"),
                "dog meme cute",
            ),
            Triple(
                setOf("🐸"),
                listOf("cuoi", "dethuong"),
                "pepe frog meme",
            ),
            Triple(
                setOf("🐵", "🙈", "🙉", "🙊", "🐒", "🦍", "🦧"),
                listOf("cuoi", "dethuong"),
                "monkey funny",
            ),
            Triple(
                setOf("🦁", "🐯", "🐅", "🐆", "🦊", "🐺", "🦈",
                    "🐊", "🦖", "🦕"),
                listOf("ngau", "soc"),
                "wild animal fierce",
            ),
            Triple(
                setOf("🕷️", "🕸️", "🦂", "🐍", "🦇", "🪳", "🦟"),
                listOf("soc"),
                "spider snake scary",
            ),
            Triple(
                setOf("🦐", "🦞", "🦀", "🦑", "🐙", "🐡", "🐠",
                    "🐟", "🍤", "🍣"),
                listOf("anuong", "dethuong"),
                "seafood sushi yummy",
            ),
            Triple(
                setOf("🦄", "🌈"),
                listOf("dethuong", "yeu"),
                "unicorn rainbow cute",
            ),
            Triple(
                setOf("🐭", "🐹", "🐰", "🦝", "🐻", "🐼", "🐻‍❄️",
                    "🐨", "🐮", "🐷", "🐽", "🐔", "🐧", "🐦", "🐤",
                    "🐣", "🐥", "🦆", "🦅", "🐗", "🐴", "🐝", "🪱",
                    "🐛", "🦋", "🐌", "🐞", "🐜", "🪰", "🪲", "🦗",
                    "🦎", "🐬", "🐳", "🐋", "🦓", "🐘", "🦛", "🦏",
                    "🐪", "🐫", "🦒", "🦘", "🦬", "🐃", "🐂", "🐄",
                    "🐎", "🐖", "🐏", "🐑", "🦙", "🐐", "🦌", "🪶",
                    "🐓", "🦃", "🦤", "🦚", "🦜", "🦢", "🦩", "🕊️",
                    "🐇", "🦨", "🦡", "🦦", "🦥", "🐁", "🐀", "🐿️",
                    "🦔", "🐢"),
                listOf("dethuong"),
                "cute animal",
            ),
            Triple(
                setOf("💐", "🌷", "🌹", "🥀", "🌺", "🌸", "🌼",
                    "🌻"),
                listOf("yeu", "dethuong"),
                "flowers bouquet",
            ),
            Triple(
                setOf("🌵", "🌲", "🌳", "🌴", "🪵", "🌱", "🌿",
                    "☘️", "🍀", "🎍", "🪴", "🎋", "🍃", "🍂", "🍁",
                    "🌾"),
                listOf("dethuong"),
                "nature plant tree",
            ),
            Triple(
                setOf("🍄"),
                listOf("anuong", "dethuong"),
                "mushroom food",
            ),
            Triple(
                setOf("🌞", "🌝", "🌛", "🌜", "🌚", "🌕", "🌖",
                    "🌗", "🌘", "🌑", "🌒", "🌓", "🌔", "🌙", "🌎",
                    "🌍", "🌏", "🪐", "💫", "⭐", "🌟", "✨", "🌠",
                    "🌌", "☀️", "🌤️", "⛅", "🌥️"),
                listOf("dethuong", "chucmung"),
                "sun moon star sky",
            ),
            Triple(
                setOf("⚡", "☄️", "💥", "🌪️", "🌀"),
                listOf("soc", "ngau"),
                "lightning explosion storm",
            ),
            Triple(
                setOf("🔥"),
                listOf("ngau", "chucmung"),
                "fire hot",
            ),
            Triple(
                setOf("☁️", "🌦️", "🌧️", "⛈️", "🌩️", "🌨️",
                    "🌬️", "💨", "💧", "💦", "☔", "☂️", "🌂",
                    "⛱️", "🌊", "🌫️"),
                listOf("buon", "dethuong"),
                "rain cloud weather ocean",
            ),
            // --- Ăn uống: mọi emoji món/đồ uống -> anuong ---
            Triple(
                setOf("🍏", "🍎", "🍐", "🍊", "🍋", "🍌", "🍉",
                    "🍇", "🍓", "🫐", "🍈", "🍒", "🍑", "🥭", "🍍",
                    "🥥", "🥝"),
                listOf("anuong"),
                "fruit yummy",
            ),
            Triple(
                setOf("🍅", "🍆", "🥑", "🥦", "🥬", "🥒", "🌶️",
                    "🫑", "🌽", "🥕", "🫒", "🧄", "🧅", "🥔", "🍠",
                    "🫘", "🥗"),
                listOf("anuong"),
                "vegetables healthy food",
            ),
            Triple(
                setOf("🥐", "🥯", "🍞", "🥖", "🥨", "🧀", "🥚",
                    "🍳", "🧈", "🥞", "🧇"),
                listOf("anuong"),
                "bread cheese egg breakfast",
            ),
            Triple(
                setOf("🥓", "🥩", "🍗", "🍖", "🦴", "🌭", "🍔",
                    "🍟", "🍕", "🫓", "🥪", "🥙", "🧆", "🌮", "🌯",
                    "🫔"),
                listOf("anuong"),
                "burger pizza meat yummy",
            ),
            Triple(
                setOf("🥘", "🫕", "🥫", "🍝", "🍜", "🍲", "🍛",
                    "🍱", "🥟", "🦪", "🍙", "🍚", "🍘", "🍥", "🥠",
                    "🥮", "🍢", "🍡"),
                listOf("anuong"),
                "noodles rice asian food yummy",
            ),
            Triple(
                setOf("🍧", "🍨", "🍦", "🥧", "🧁", "🍰", "🍮",
                    "🍭", "🍬", "🍫", "🍿", "🍩", "🍪", "🌰", "🥜",
                    "🍯"),
                listOf("anuong", "dethuong"),
                "dessert cake sweet yummy",
            ),
            Triple(
                setOf("🎂", "🎁", "🧧", "🎀", "🎆", "🎇", "🧨",
                    "🎎", "🎏", "🎐", "🏮"),
                listOf("chucmung", "anuong"),
                "birthday party gift",
            ),
            Triple(
                setOf("🥛", "🍼", "🫖", "☕", "🍵", "🧃", "🥤",
                    "🧋", "🍶", "🧉", "🧊"),
                listOf("anuong"),
                "coffee tea bubble tea drink",
            ),
            Triple(
                setOf("🍺", "🍻", "🥂", "🍷", "🥃", "🍸", "🍹",
                    "🍾"),
                listOf("anuong", "chucmung"),
                "cheers beer wine drinking",
            ),
            Triple(
                setOf("🥄", "🍴", "🍽️", "🥣", "🥡", "🥢", "🧂"),
                listOf("anuong"),
                "eating utensils food",
            ),
            // --- Hoạt động ---
            Triple(
                setOf("⚽", "🏀", "🏈", "⚾", "🥎", "🎾", "🏐",
                    "🏉", "🥏", "🎱", "🪀", "🏓", "🏸", "🏒", "🏑",
                    "🥍", "🏏", "🪃", "🥅", "⛳", "🪁", "🏹", "🤿",
                    "🎽", "🛹", "🛼", "🛷", "⛸️", "🥌", "🎿", "🪂"),
                listOf("ngau", "cuoi"),
                "sports ball playing",
            ),
            Triple(
                setOf("🎣"),
                listOf("anuong", "cuoi"),
                "fishing",
            ),
            Triple(
                setOf("🥊", "🥋"),
                listOf("ngau", "gian"),
                "boxing martial arts",
            ),
            Triple(
                setOf("🏆", "🥇", "🥈", "🥉", "🏅", "🎖️", "🏵️",
                    "🎗️", "🏁"),
                listOf("chucmung", "ngau"),
                "winner trophy champion",
            ),
            Triple(
                setOf("🎫", "🎟️", "🎪", "🎭", "🎬"),
                listOf("chucmung", "cuoi"),
                "circus theater movie ticket",
            ),
            Triple(
                setOf("🎨", "🖼️", "🧵", "🪡", "🧶"),
                listOf("dethuong", "cuoi"),
                "art painting craft",
            ),
            Triple(
                setOf("🎤", "🎧", "🎼", "🎹", "🥁", "🪘", "🎷",
                    "🎺", "🪗", "🎸", "🪕", "🎻", "🎵", "🎶", "📻"),
                listOf("cuoi", "dethuong"),
                "music singing instrument",
            ),
            Triple(
                setOf("🎲", "🎯", "🎳", "🎮", "🎰", "🧩", "🕹️"),
                listOf("cuoi"),
                "gaming playing game",
            ),
            Triple(
                setOf("♟️"),
                listOf("nghi"),
                "chess thinking",
            ),
            // --- Du lịch & địa điểm ---
            Triple(
                setOf("🚗", "🚕", "🚙", "🚌", "🚎", "🏎️", "🚐",
                    "🛻", "🚚", "🚛", "🚜"),
                listOf("chao", "ngau"),
                "car driving travel",
            ),
            Triple(
                setOf("🚓", "🚑", "🚒", "🚨"),
                listOf("soc", "dilam"),
                "emergency police ambulance",
            ),
            Triple(
                setOf("🏍️", "🛵", "🚲", "🛴"),
                listOf("chao", "ngau"),
                "motorbike bicycle riding",
            ),
            Triple(
                setOf("🚏", "🛣️", "🛤️", "🛢️", "⛽", "🚥", "🚦",
                    "🛑", "🚧"),
                listOf("nghi", "soc"),
                "traffic road sign",
            ),
            Triple(
                setOf("⚓", "⛵", "🛶", "🚤", "🛳️", "⛴️", "🛥️",
                    "🚢"),
                listOf("chao", "dethuong"),
                "boat ship travel",
            ),
            Triple(
                setOf("✈️", "🛩️", "🛫", "🛬", "💺", "🚁", "🚟",
                    "🚠", "🚡", "🛰️", "🚀"),
                listOf("chao", "soc"),
                "airplane flying rocket travel",
            ),
            Triple(
                setOf("🛎️", "🧳"),
                listOf("chao", "dethuong"),
                "travel luggage hotel",
            ),
            Triple(
                setOf("⌛", "⏳", "⌚", "⏱️", "⏲️", "🕰️", "🕛",
                    "🕧", "🕐", "🕜", "🕑", "🕝", "🕒", "🕞", "🕓",
                    "🕟", "🕔", "🕠", "🕕", "🕡", "🕖", "🕢", "🕗",
                    "🕣", "🕘", "🕤", "🕙", "🕥", "🕚", "🕦", "🌡️"),
                listOf("dilam", "nghi"),
                "time clock deadline",
            ),
            Triple(
                setOf("⏰"),
                listOf("ngu", "dilam"),
                "alarm clock wake up",
            ),
            Triple(
                setOf("🏠", "🏡", "🏘️", "🏚️", "⛺"),
                listOf("yeu", "dethuong"),
                "home house cozy",
            ),
            Triple(
                setOf("🏗️", "🏭", "🏢", "🏬", "🏣", "🏤", "🏥",
                    "🏦", "🏨", "🏩", "🏪", "🏫", "🏛️"),
                listOf("dilam"),
                "office building work school",
            ),
            Triple(
                setOf("⛪", "🕌", "🕍", "🛕", "🕋", "☮️", "✝️",
                    "☪️", "🕉️", "☸️", "✡️", "🔯", "🕎", "☯️",
                    "☦️", "🛐"),
                listOf("chao", "dethuong"),
                "church mosque temple pray",
            ),
            Triple(
                setOf("⛲", "🌁", "🌃", "🏙️", "🌄", "🌅", "🌆",
                    "🌇", "🌉", "♨️", "🎠", "🛝", "🎡", "🎢", "💈"),
                listOf("dethuong", "cuoi"),
                "city sunset amusement park",
            ),
            // --- Đồ vật ---
            Triple(
                setOf("📱", "📲", "💻", "⌨️", "🖥️", "🖨️", "🖱️",
                    "🖲️", "🗜️", "💽", "💾", "💿", "📀", "📼", "📹",
                    "🎥", "📽️", "🎞️", "📞", "☎️", "📟", "📠", "📺",
                    "🎙️", "🎚️", "🎛️", "🧭", "📡", "🔋", "🪫", "🔌"),
                listOf("dilam"),
                "computer phone technology working",
            ),
            Triple(
                setOf("💡", "🔦", "🕯️", "🪔"),
                listOf("nghi", "chucmung"),
                "idea lightbulb",
            ),
            Triple(
                setOf("🧯"),
                listOf("soc", "dilam"),
                "fire extinguisher emergency",
            ),
            Triple(
                setOf("⚖️", "🪜", "🧰", "🔧", "🔨", "⚒️", "🛠️",
                    "⛏️", "🪚", "🔩", "⚙️", "🪤", "🧱", "⛓️", "🧲"),
                listOf("dilam"),
                "tools fixing work",
            ),
            Triple(
                setOf("🔫", "💣", "🪓", "🔪", "🗡️", "⚔️", "🛡️"),
                listOf("ngau", "soc"),
                "weapon fighting",
            ),
            Triple(
                setOf("🏺", "⚗️", "🔭", "🔬", "🕳️", "🧬", "🦠",
                    "🧫", "🧪"),
                listOf("nghi", "dilam"),
                "science experiment",
            ),
            Triple(
                setOf("🧹", "🪠", "🧺", "🧻", "🚰", "🚿", "🛁",
                    "🧼", "🪥", "🪒", "🧽", "🧴"),
                listOf("dethuong", "ngu"),
                "bath clean shower",
            ),
            Triple(
                setOf("🔑", "🗝️", "🚪", "🪑", "🛋️", "🪞", "🪟"),
                listOf("dethuong"),
                "home key door furniture",
            ),
            Triple(
                setOf("🛍️", "🛒"),
                listOf("chucmung", "dethuong"),
                "shopping sale",
            ),
            Triple(
                setOf("💌"),
                listOf("yeu", "chu"),
                "love letter",
            ),
            Triple(
                setOf("✉️", "📩", "📨", "📧", "📥", "📤", "📦",
                    "🏷️", "🪧", "📪", "📫", "📬", "📭", "📮", "📯",
                    "📜", "📃", "📄", "📑", "🧾", "📊", "📈", "📉",
                    "🗒️", "🗓️", "📆", "📅", "🗑️", "📇", "🗃️",
                    "🗳️", "🗄️", "📋", "📁", "📂", "🗂️", "🗞️",
                    "📰", "📓", "📔", "📒", "📕", "📗", "📘", "📙",
                    "📚", "📖", "🔖", "🧷", "🔗", "📎", "🖇️", "📐",
                    "📏", "🧮", "📌", "📍", "✂️", "🔍", "🔎"),
                listOf("dilam"),
                "office documents studying work",
            ),
            Triple(
                setOf("🔏", "🔐", "🔒", "🔓"),
                listOf("nghi", "chu"),
                "lock security password",
            ),
            // --- Biểu tượng & cờ ---
            Triple(
                setOf("⛎", "♈", "♉", "♊", "♋", "♌", "♍", "♎",
                    "♏", "♐", "♑", "♒", "♓"),
                listOf("nghi", "dethuong"),
                "zodiac horoscope",
            ),
            Triple(
                setOf("🆔", "⚛️", "🉑", "☢️", "☣️", "⚠️", "🚸",
                    "🔱", "⚜️", "🔰", "♻️", "🈯", "💹", "❇️", "✳️",
                    "🌐", "💠", "Ⓜ️"),
                listOf("chu", "nghi"),
                "symbol sign warning",
            ),
            Triple(
                setOf("📴", "📳", "📵", "🔞", "🚭", "🚷", "🚯",
                    "🚳", "🚱", "🚫", "⛔", "📛"),
                listOf("gian", "chu"),
                "prohibited no sign",
            ),
            Triple(
                setOf("🈶", "🈚", "🈸", "🈺", "🈷️", "✴️", "🆚",
                    "💮", "🉐", "㊙️", "㊗️", "🈴", "🈵", "🈹", "🈲",
                    "🅰️", "🅱️", "🆎", "🆑", "🅾️", "🆘", "🏧", "🚾",
                    "♿", "🅿️", "🈳", "🈂️", "🛂", "🛃", "🛄", "🛅",
                    "🚹", "🚺", "🚼", "⚧️", "🚻", "🚮", "🎦", "📶",
                    "🈁", "🔣", "ℹ️", "🔤", "🔡", "🔠", "🆖", "🆗",
                    "🆙", "🆒", "🆕", "🆓", "0️⃣", "1️⃣", "2️⃣", "3️⃣",
                    "4️⃣", "5️⃣", "6️⃣", "7️⃣", "8️⃣", "9️⃣", "🔟",
                    "🔢", "#️⃣", "*️⃣", "⏏️", "▶️", "⏸️", "⏯️", "⏹️",
                    "⏺️", "⏭️", "⏮️", "⏩", "⏪", "⏫", "⏬", "◀️",
                    "🔼", "🔽", "➡️", "⬅️", "⬆️", "⬇️", "↗️", "↘️",
                    "↙️", "↖️", "↕️", "↔️", "↪️", "↩️", "⤴️", "⤵️",
                    "🔀", "🔁", "🔂", "🔄", "🔃", "➕", "➖", "➗",
                    "✖️", "♾️", "™️", "©️", "®️", "〰️", "➰", "➿",
                    "🔚", "🔙", "🔛", "🔝", "🔜", "〽️", "🔅", "🔆"),
                listOf("chu"),
                "sign symbol text",
            ),
            Triple(
                setOf("❌", "⭕", "✅", "❎"),
                listOf("chu", "chao"),
                "yes no check mark",
            ),
            Triple(
                setOf("💯"),
                listOf("chu", "chucmung"),
                "100 percent perfect",
            ),
            Triple(
                setOf("❗", "❕", "❓", "❔", "‼️", "⁉️"),
                listOf("soc", "nghi"),
                "question exclamation surprise",
            ),
            Triple(
                setOf("🏳️‍🌈", "🏳️‍⚧️"),
                listOf("yeu", "dethuong"),
                "rainbow pride flag",
            ),
            Triple(
                setOf("🏴‍☠️"),
                listOf("ngau", "soc"),
                "pirate flag",
            ),
            Triple(
                setOf("🇻🇳"),
                listOf("chao", "chucmung"),
                "vietnam flag",
            ),
            Triple(
                setOf("🚩", "🎌", "🏴", "🏳️", "🇺🇸", "🇬🇧", "🇯🇵",
                    "🇰🇷", "🇨🇳", "🇹🇭", "🇸🇬", "🇲🇾", "🇮🇩", "🇵🇭",
                    "🇮🇳", "🇦🇺", "🇨🇦", "🇫🇷", "🇩🇪", "🇮🇹", "🇪🇸",
                    "🇵🇹", "🇳🇱", "🇧🇪", "🇨🇭", "🇦🇹", "🇸🇪", "🇳🇴",
                    "🇩🇰", "🇫🇮", "🇮🇪", "🇵🇱", "🇨🇿", "🇭🇺", "🇬🇷",
                    "🇹🇷", "🇷🇺", "🇺🇦", "🇧🇷", "🇦🇷", "🇲🇽", "🇨🇱",
                    "🇨🇴", "🇵🇪", "🇿🇦", "🇪🇬", "🇳🇬", "🇰🇪", "🇲🇦",
                    "🇸🇦", "🇦🇪", "🇶🇦", "🇰🇼", "🇮🇱", "🇮🇷", "🇮🇶",
                    "🇵🇰", "🇧🇩", "🇱🇰", "🇳🇵", "🇲🇲", "🇰🇭", "🇱🇦",
                    "🇧🇳", "🇭🇰", "🇹🇼", "🇲🇴", "🇳🇿"),
                listOf("chao", "chucmung"),
                "country flag travel",
            ),
        )

    /** Biểu cảm sticker liên quan cho 1 emoji, chính trước phụ. */
    fun stickerKeywords(emoji: String): List<String> =
        GROUPS.firstOrNull { emoji in it.first }?.second
            ?: categoryKeywords(emoji)

    /** Truy vấn KLIPY cho 1 emoji (theo nghĩa thật, không cười chung). */
    fun klipyQuery(emoji: String): String =
        GROUPS.firstOrNull { emoji in it.first }?.third
            ?: when (categoryOf(emoji)) {
                "animals" -> "cute animal"
                "food" -> "food yummy"
                "activities" -> "sports playing fun"
                "travel" -> "travel journey"
                "people" -> "person gesture"
                "flags" -> "country flag"
                "objects" -> "object thing"
                "symbols" -> "symbol sign"
                else -> "funny reaction"
            }

    fun categoryOf(emoji: String): String =
        CATEGORIES.firstOrNull { emoji in it.emojis }?.id ?: "smileys"

    private fun categoryKeywords(emoji: String): List<String> =
        when (categoryOf(emoji)) {
            "animals" -> listOf("dethuong")
            "food" -> listOf("anuong")
            "activities" -> listOf("cuoi", "ngau")
            "people" -> listOf("dethuong", "chao")
            "travel" -> listOf("chao", "dethuong")
            "objects" -> listOf("dilam")
            "symbols" -> listOf("chu")
            "flags" -> listOf("chao", "chucmung")
            else -> listOf("cuoi")
        }

    /** Biểu cảm của file sticker pack30_/packdl_<biểu cảm>_...;
     *  file khác trả null. */
    fun stickerExpression(fileName: String): String? {
        val name = fileName.lowercase()
        for (prefix in listOf("pack30_", "packdl_")) {
            if (name.startsWith(prefix)) {
                return name.removePrefix(prefix)
                    .substringBefore('_').ifEmpty { null }
            }
        }
        return null
    }

    /** Tên file sticker có khớp biểu cảm này không. File đóng
     *  gói/tải thêm khớp đúng đoạn biểu cảm trong tên (không
     *  khớp chuỗi con như "he"/"om" từng kéo sticker lệch chủ
     *  đề vào gợi ý); file tên tự do khớp token biểu cảm. */
    fun matchesSticker(fileName: String, emoji: String): Boolean {
        val expressions = stickerKeywords(emoji)
        val expression = stickerExpression(fileName)
        if (expression != null) return expression in expressions
        val tokens = fileName.lowercase()
            .split('-', '_', '.').toSet()
        return expressions.any { it in tokens }
    }

    /** Hạng liên quan của sticker với emoji: biểu cảm chính 0,
     *  phụ 1..., không khớp cuối. Dải gợi ý xếp theo hạng này
     *  trước khi xen kẽ đóng gói/tải thêm để biểu cảm chính
     *  (vd anuong của 😋) không bị biểu cảm phụ lấn hết ô. */
    fun suggestionRank(fileName: String, emoji: String): Int {
        val expressions = stickerKeywords(emoji)
        val expression = stickerExpression(fileName)
        val index = if (expression != null) {
            expressions.indexOf(expression)
        } else {
            val tokens = fileName.lowercase()
                .split('-', '_', '.').toSet()
            expressions.indexOfFirst { it in tokens }
        }
        return if (index >= 0) index else expressions.size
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
