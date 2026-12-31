// Adapted from NeriPlayer (cwuom and contributors), GPL-3.0. See docs/lyric-alignment.md.
package com.origami.files.media.alignment

fun isLyricCreditOrNoticeLine(text: String): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return false
    val lower = trimmed.lowercase()
    if (
        LyricNoticePhrases.any { it in lower } ||
        LyricNoticePrefixRegex.containsMatchIn(lower) ||
        LyricPromotionNoticeRegex.containsMatchIn(lower)
    ) {
        return true
    }
    val bi = OpeningBrackets.indexOf(trimmed.first())
    val line = if (bi >= 0 && trimmed.length > 2 && trimmed.last() == ClosingBrackets[bi]) {
        trimmed.substring(1, trimmed.length - 1).trim()
    } else {
        trimmed
    }
    val sep = line.indexOfAny(CreditSeparators)
    if (sep in 1..MAX_CREDIT_PREFIX_LENGTH && line.substring(sep + 1).isNotBlank()) {
        return isCreditRolePrefix(line.substring(0, sep).trim())
    }
    val roles = EnglishByCreditRegex.matchEntire(line)?.groupValues?.get(1) ?: return false
    val words = EnglishWordRegex.findAll(roles.lowercase()).map { it.value }.toList()
    return words.all { it in EnglishCreditRoleWords || it in EnglishCreditStopWords } && words.any { it in EnglishStrictByRoles }
}

private fun isCreditRolePrefix(prefix: String): Boolean {
    val normalized = prefix.lowercase().replace("b站", " bilibili ")
    if (!CreditPrefixCharsRegex.matches(normalized)) return false
    val tokens = CreditPrefixTokenRegex.findAll(normalized).map { it.value }.toList()
        .takeIf { it.size <= MAX_CREDIT_PREFIX_TOKENS }?.filterNot(EnglishCreditStopWords::contains) ?: return false
    return tokens.isNotEmpty() && tokens.all { it in EnglishCreditRoleWords || isSegmentableCjkRole(it) }
}

private fun isSegmentableCjkRole(token: String): Boolean {
    val ok = BooleanArray(token.length + 1).also { it[0] = true }
    for (end in 1..token.length) {
        for (start in maxOf(0, end - MAX_CJK_ROLE_WORD_LENGTH) until end) {
            if (ok[start] && token.substring(start, end) in CjkCreditRoleWords) {
                ok[end] = true
                break
            }
        }
    }
    return ok[token.length]
}

private const val MAX_CREDIT_PREFIX_LENGTH = 40
private const val MAX_CREDIT_PREFIX_TOKENS = 8
private const val MAX_CJK_ROLE_WORD_LENGTH = 5
private const val CjkRoleChars = """\u4e00-\u9fff\u3400-\u4dbf\uac00-\ud7a3"""
private const val OpeningBrackets = "【[(（「『〖<《"
private const val ClosingBrackets = "】])）」』〗>》"
private val CreditSeparators = charArrayOf(':', '：')
private val CreditPrefixCharsRegex = Regex("""[a-z$CjkRoleChars \u3000/／&＆·・.\-、,，|+_]+""")
private val CreditPrefixTokenRegex = Regex("""[a-z]+|[$CjkRoleChars]+""")
private val EnglishByCreditRegex = Regex("""^([A-Za-z][A-Za-z&/ ]{1,40}?)\s+by\s*[:：\-]?\s+\S.*$""", RegexOption.IGNORE_CASE)
private val EnglishWordRegex = Regex("""[a-z]+""")
private val LyricNoticePrefixRegex = Regex("""^(?:©|℗|copyright\s*(?:©|\(c\)))""")
private val LyricPromotionNoticeRegex = Regex(
    listOf(
        """未经.{0,12}(?:许可|授权|同意|允许).*?(?:不得|禁止|请勿|翻唱|盗版)""", """本作品声明.*?著作权权利保留.*?不得""",
        """本作品[^\s\p{P}]{0,20}授权""", """^[\p{P}\s]*(?:本(?:歌曲|单曲|专辑|录音))?已获得[^\s\p{P}]{0,20}授权""",
        """版权所有\s*未经\s*许可\s*请勿\s*使用""", """本字幕由\s*tme\s*ai\s*技术生成""", """部分素材源自网络""",
        """酷我音乐.*?特别出品""", """酷狗.*?星曜计划""", """星曜计划.*?企划""", """酷狗.*?国潮""", """听国潮.*?酷狗""",
        """酷狗音乐.*?就是歌多""", """万物皆可\s*dj.{0,2}企划""", """听\s*dj\s*[,，]\s*到中国酷狗""", """本歌曲来自.{0,2}飓风计划""",
        """10亿现金激励.{0,2}千亿流量扶持""", """此歌曲由\s*vemus\s*未音\s*app""", """^[\p{P}\s]*(?:酷狗(?:音乐)?\s*)?黑胶复刻(?:版|计划)?[\p{P}\s]*$""",
        """此歌曲为没有填词的纯音乐""", """纯音乐\s*[,，]?\s*请(?:您)?欣赏""", """想听的歌在评\s*论区""",
    ).joinToString("|"),
)

private val LyricNoticePhrases = listOf(
    "未经著作权人", "未經著作權人", "不得翻唱", "不得翻录", "不得翻錄", "请勿翻唱", "請勿翻唱", "禁止翻唱",
    "严禁翻唱", "不得转载", "禁止转载", "不得商用", "禁止商用", "版权所有", "版權所有", "享有本翻译作品",
    "翻译作品的著作权", "歌词翻译由", "大模型提供", "歌词贡献者", "翻译贡献者", "all rights reserved",
    "unauthorized reproduction", "嚴禁翻唱", "不得轉載", "禁止轉載", "享有本翻譯作品", "翻譯作品的著作權",
    "歌詞翻譯由", "歌詞貢獻者", "翻譯貢獻者",
)
private val EnglishCreditStopWords = setOf("by", "and", "of", "the", "feat", "ft", "featuring", "co", "with", "for")
private val EnglishStrictByRoles = setOf(
    "lyrics", "produced", "composed", "arranged", "mixed", "mastered", "recorded", "engineered", "programmed",
)
private val EnglishCreditRoleWords = (
    "lyrics,lyric,lyricist,lyricists,words,written,writer,writers,composed,composer,composers,composition,music," +
        "arranged,arranger,arrangers,arrangement,produced,producer,producers,production,executive,vocal,vocals,vocalist," +
        "backing,background,chorus,harmony,harmonies,recorded,recording,engineer,engineers,engineered,engineering," +
        "assistant,studio,studios,mixed,mixing,mix,mixer,mastered,mastering,master,guitar,guitars,guitarist,acoustic," +
        "electric,bass,bassist,drum,drums,drummer,percussion,keyboard,keyboards,keys,piano,pianist,synth,synthesizer," +
        "strings,string,violin,viola,cello,orchestra,conductor,programming,programmed,programmer,editing,editor,edited," +
        "tuning,cover,art,artwork,design,designer,director,visual,photography,photographer,op,sp,publisher,publishing," +
        "published,label,distribution,distributed,copyright,special,thanks,supervisor,coordinator,manager,marketing," +
        "promotion,planning,planner,presented,original,singer,artist,performed,sound,project,video,mv,bilibili,weibo," +
        "wechat,email,contact,qq,douyin,tiktok,instagram,youtube,twitter"
    ).split(',').toSet()
private val CjkCreditRoleWords = (
    "作词,作詞,作曲,词曲,詞曲,填词,填詞,词,詞,曲,歌,作词人,作詞人,作曲人,编曲人,編曲人,词作者,曲作者,作者,歌词,歌詞,翻译,翻譯,校对,校對," +
        "编曲,編曲,编配,編配,配器,编写,編寫,制作,製作,制作人,製作人,制作方,製作方,出品,出品人,出品方,联合,聯合,发行,發行,发行方,發行方," +
        "出版,版权,版權,版权方,版權方,授权,授權,代理,统筹,統籌,策划,策劃,企划,企劃,监制,監製,总监,總監,总,總,执行,執行,艺人,藝人,经纪,經紀," +
        "宣传,宣傳,推广,推廣,宣发,宣發,宣推,营销,營銷,市场,市場,商务,商務,合作,媒介,媒体,媒體,运营,運營,项目,項目,负责人,負責人,助理," +
        "制片,製片,制片人,製片人,全网,全網,数字,數字,音乐,音樂,人声,人聲,和声,和聲,和音,伴唱,配唱,演唱,演唱者,原唱,歌手,主唱," +
        "录音,錄音,录音师,錄音師,录音棚,錄音棚,录音室,錄音室,录制,錄製,混音,混音师,混音師,缩混,縮混,混缩,混縮,母带,母帶,处理,處理," +
        "工程,工程师,工程師,后期,後期,编辑,編輯,修音,调音,調音,音频,音頻,音效,采样,採樣,编程,編程,节奏,節奏,鼓,鼓手,吉他,吉他手," +
        "贝斯,貝斯,贝司,貝司,键盘,鍵盤,钢琴,鋼琴,合成器,弦乐,弦樂,絃樂,弦乐团,弦樂團,絃樂團,乐团,樂團,乐队,樂隊,管乐,管樂,铜管,銅管," +
        "木管,打击乐,打擊樂,提琴,小提琴,中提琴,大提琴,长笛,長笛,萨克斯,薩克斯,小号,小號,古筝,古箏,二胡,琵琶,笛子,竹笛,唢呐,嗩吶," +
        "扬琴,揚琴,口琴,手风琴,手風琴,指挥,指揮,首席,演奏,乐手,樂手,器乐,器樂,封面,设计,設計,视觉,視覺,美术,美術,摄影,攝影,插画,插畫," +
        "海报,海報,视频,視頻,影像,导演,導演,文案,鸣谢,鳴謝,特别,特別,感谢,感謝,工作室,公司,厂牌,廠牌,监听,監聽,微博,公众号,公眾號," +
        "抖音,快手,微信,邮箱,郵箱,联系,聯繫,群,羣,작사,작곡,편곡,보컬"
    ).split(',').toSet()
