package com.arrivaldesk.capture

import java.time.LocalDate
import java.util.Locale

/** Standard MRZ lengths/check digits. A passing checksum is not an identity/authenticity check. */
object Mrz {
    const val SYMBOLS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789<"
    data class Result(val format: String, val raw: String, val valid: Boolean, val checks: List<String>)
    fun digit(s: String): Char {
        val weights = intArrayOf(7, 3, 1)
        val sum = s.mapIndexed { i, c ->
            val v = when(c) { '<' -> 0; in '0'..'9' -> c - '0'; in 'A'..'Z' -> c - 'A' + 10; else -> return '?' }
            v * weights[i % 3]
        }.sum()
        return ('0'.code + sum % 10).toChar()
    }
    private fun date(s: String): Boolean {
        if (!s.matches(Regex("[0-9]{6}"))) return false
        val y = s.substring(0, 2).toInt()
        val m = s.substring(2, 4).toInt()
        val d = s.substring(4, 6).toInt()
        return listOf(1900 + y, 2000 + y).any { runCatching { LocalDate.of(it,m,d) }.isSuccess }
    }
    fun normalize(s: String): String = s.uppercase(Locale.ROOT).lineSequence()
        .map { it.replace(Regex("\\s+"), "") }.filter { it.isNotEmpty() }.joinToString("\n")
    fun parse(s: String): Result {
        val raw = normalize(s)
        val l = raw.split('\n')
        val format = when(l.map { it.length }) {
            listOf(44,44) -> "TD3"
            listOf(36,36) -> "TD2"
            listOf(30,30,30) -> "TD1"
            else -> return Result("Unknown", raw,false,listOf("Unexpected line lengths"))
        }
        if (l.any { line -> line.any { it !in SYMBOLS } }) return Result(format,raw,false,listOf("Unsupported character"))
        val a=l[0]; val b=l[1]
        val fails=mutableListOf<String>()
        fun check(label:String, data:String, expected:Char, extra:Boolean=true) {
            if (!extra || expected !in '0'..'9' || digit(data)!=expected) fails += label
        }
        fun alpha(s:String)=s.all{ it in 'A'..'Z' || it=='<' }
        fun structure(ok:Boolean){if(!ok)fails+="Field structure"}
        if(format=="TD1"){
            check("Document number",a.substring(5,14),a[14])
            check("Date of birth",b.substring(0,6),b[6],date(b.substring(0,6)))
            check("Expiry",b.substring(8,14),b[14],date(b.substring(8,14)))
            check("Composite",a.substring(5,30)+b.substring(0,7)+b.substring(8,15)+b.substring(18,29),b[29])
            structure(alpha(a.substring(0,5))&&alpha(b.substring(15,18))&&b[7] in "FMX<"&&alpha(l[2])&&l[2].any{it in 'A'..'Z'})
        }else{
            check("Document number",b.substring(0,9),b[9])
            check("Date of birth",b.substring(13,19),b[19],date(b.substring(13,19)))
            check("Expiry",b.substring(21,27),b[27],date(b.substring(21,27)))
            if(format=="TD3"){
                if(!(b.substring(28,42)=="<".repeat(14)&&b[42]=='<')) check("Optional",b.substring(28,42),b[42])
                check("Composite",b.substring(0,10)+b.substring(13,20)+b.substring(21,43),b[43])
            }else check("Composite",b.substring(0,10)+b.substring(13,20)+b.substring(21,35),b[35])
            structure(alpha(a)&&a.substring(5).any{it in 'A'..'Z'}&&alpha(b.substring(10,13))&&b[20] in "FMX<")
        }
        return Result(format,raw,fails.isEmpty(),fails)
    }
    /** Exact-length candidates only. Never invent missing filler characters or repair names. */
    fun candidates(text: String, hint: String): List<Result> {
        val lines=normalize(text).split('\n')
        val formats=if(hint=="Auto")listOf("TD3","TD2","TD1")else listOf(hint)
        val out=mutableListOf<Result>()
        for(f in formats){
            val n=if(f=="TD1")3 else 2
            for(i in 0..(lines.size-n)) {
                val r=parse(lines.subList(i,i+n).joinToString("\n"))
                if(r.valid&&r.format==f)out+=r
            }
        }
        return out.distinctBy{it.raw}
    }
}
