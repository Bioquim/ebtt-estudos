package com.miqueias.ebtt

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import androidx.core.content.FileProvider
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.random.Random

// ---------- Modelo ----------
data class Questao(
    val id: String, val origem: String, val fonte: String, val disciplina: String,
    val tema: String, val enunciado: String, val alternativas: List<String>,
    val resposta: String, val comentario: String
)

fun carregarBanco(ctx: Context): List<Questao> {
    // Nunca derruba o app: qualquer falha de leitura/parse vira banco vazio
    // (a UI mostra tela amigável) e questão malformada é só ignorada.
    val resultado = mutableListOf<Questao>()
    var parte = 1
    while (parte <= 20) {
        val txt = try {
            ctx.assets.open("questoes-$parte.json").bufferedReader().readText()
        } catch (e: Exception) { break }
        val arr = try { JSONArray(txt) } catch (e: Exception) { break }
        for (i in 0 until arr.length()) {
            try {
                val o = arr.optJSONObject(i) ?: continue
                val alts = o.optJSONArray("alternativas") ?: continue
                val lista = (0 until alts.length()).map { alts.optString(it) }
                    .filter { it.isNotBlank() }
                val enunciado = o.optString("enunciado")
                val resposta = o.optString("resposta")
                if (enunciado.isBlank() || lista.size < 2 || resposta.isBlank()) continue
                resultado.add(Questao(
                    o.optString("id", "q-${parte}-$i"), o.optString("origem", "treino"),
                    o.optString("fonte"), o.optString("disciplina", "Biologia"),
                    o.optString("tema"), enunciado, lista, resposta,
                    o.optString("comentario")))
            } catch (e: Exception) { /* ignora questão malformada */ }
        }
        parte++
    }
    return resultado
}

// ---------- Material de estudo (fichas, flashcards, vídeos) ----------
// Conteúdo ancorado no padrão cobrado pela maioria dos editais EBTT de IF
// (relatório de editais 2025–2026) e nas questões reais do banco: bloco do
// tema, subtópicos do programa típico e distinções que a banca explora.
data class VideoAula(val titulo: String, val canal: String, val url: String)
data class Conceito(val titulo: String, val texto: String)
data class CartaTema(val frente: String, val verso: String)
data class TemaEstudo(
    val id: String, val semana: Int, val titulo: String, val disciplina: String,
    val bloco: String, val referencia: String,
    val banca: List<String>, val conceitos: List<Conceito>,
    val pegadinhas: List<String>, val resumo: String,
    val flashcards: List<CartaTema>, val videos: List<VideoAula>
)

private fun JSONArray?.paraTextos(): List<String> {
    if (this == null) return emptyList()
    return (0 until length()).map { optString(it) }.filter { it.isNotBlank() }
}

fun carregarEstudo(ctx: Context): List<TemaEstudo> {
    // Parse defensivo: arquivo ausente/malformado vira lista vazia e a UI
    // mostra estado vazio desenhado; tema malformado é só ignorado.
    val resultado = mutableListOf<TemaEstudo>()
    var semana = 1
    while (semana <= 12) {
        val txt = try {
            ctx.assets.open("estudo-semana$semana.json").bufferedReader().readText()
        } catch (e: Exception) { break }
        val raiz = try { JSONObject(txt) } catch (e: Exception) { break }
        val temas = raiz.optJSONArray("temas") ?: JSONArray()
        for (i in 0 until temas.length()) {
            try {
                val o = temas.optJSONObject(i) ?: continue
                val ficha = o.optJSONObject("ficha") ?: JSONObject()
                val padrao = o.optJSONObject("padrao") ?: JSONObject()
                val conceitosArr = ficha.optJSONArray("conceitos") ?: JSONArray()
                val conceitos = (0 until conceitosArr.length()).mapNotNull { j ->
                    val c = conceitosArr.optJSONObject(j) ?: return@mapNotNull null
                    val t = c.optString("titulo"); val x = c.optString("texto")
                    if (t.isBlank() && x.isBlank()) null else Conceito(t, x)
                }
                val cartasArr = o.optJSONArray("flashcards") ?: JSONArray()
                val cartas = (0 until cartasArr.length()).mapNotNull { j ->
                    val c = cartasArr.optJSONObject(j) ?: return@mapNotNull null
                    val f = c.optString("frente"); val v = c.optString("verso")
                    if (f.isBlank() || v.isBlank()) null else CartaTema(f, v)
                }
                val videosArr = o.optJSONArray("videos") ?: JSONArray()
                val videos = (0 until videosArr.length()).mapNotNull { j ->
                    val v = videosArr.optJSONObject(j) ?: return@mapNotNull null
                    val url = v.optString("url")
                    if (!url.startsWith("https://")) null
                    else VideoAula(v.optString("titulo", "Videoaula"),
                        v.optString("canal"), url)
                }
                val titulo = o.optString("titulo")
                if (titulo.isBlank()) continue
                resultado.add(TemaEstudo(
                    o.optString("id", "tema-$semana-$i"),
                    o.optInt("semana", semana), titulo,
                    o.optString("disciplina", "Biologia"),
                    padrao.optString("bloco", o.optString("bloco")),
                    padrao.optString("referencia", o.optString("referencia")),
                    ficha.optJSONArray("banca").paraTextos(), conceitos,
                    ficha.optJSONArray("pegadinhas").paraTextos(),
                    ficha.optString("resumo"), cartas, videos))
            } catch (e: Exception) { /* ignora tema malformado */ }
        }
        semana++
    }
    return resultado
}

// ---------- Persistência (offline) ----------
class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("ebtt", Context.MODE_PRIVATE)
    fun getBool(k: String) = p.getBoolean(k, false)
    fun setBool(k: String, v: Boolean) = p.edit().putBoolean(k, v).apply()
    fun getTema(): String =
        try { p.getString("tema", "auto") } catch (e: Exception) { null }
            ?.takeIf { it in setOf("auto", "claro", "escuro") } ?: "auto"
    fun setTema(v: String) = p.edit().putString("tema", v).apply()
    fun historico(): JSONArray = try {
        JSONArray(p.getString("historico", "[]") ?: "[]")
    } catch (e: Exception) { JSONArray() }
    fun registrar(q: Questao, acertou: Boolean, chute: Boolean) {
        val h = historico()
        h.put(JSONObject().apply {
            put("id", q.id); put("disciplina", q.disciplina); put("tema", q.tema)
            put("origem", q.origem); put("acertou", acertou); put("chute", chute)
            put("data", LocalDate.now().toString())
        })
        p.edit().putString("historico", h.toString()).apply()
    }
    fun idsRespondidas(): Set<String> {
        val h = historico(); val s = mutableSetOf<String>()
        for (i in 0 until h.length()) h.optJSONObject(i)?.optString("id")
            ?.takeIf { it.isNotBlank() }?.let { s.add(it) }
        return s
    }
    fun idsErros(): List<String> {
        val h = historico(); val ult = linkedMapOf<String, JSONObject>()
        for (i in 0 until h.length()) {
            val o = h.optJSONObject(i) ?: continue
            val id = o.optString("id"); if (id.isNotBlank()) ult[id] = o
        }
        return ult.values.filter { !it.optBoolean("acertou") || it.optBoolean("chute") }
            .map { it.optString("id") }
    }
    // Repetição espaçada: cardId -> {estagio, vencimento(ISO)}. Parse
    // defensivo: registro malformado é ignorado, nunca derruba o app.
    fun estadoCartas(): Map<String, Pair<Int, LocalDate>> {
        val raiz = try {
            JSONObject(p.getString("flashcards", "{}") ?: "{}")
        } catch (e: Exception) { JSONObject() }
        val mapa = mutableMapOf<String, Pair<Int, LocalDate>>()
        val chaves = raiz.keys()
        while (chaves.hasNext()) {
            val id = chaves.next()
            try {
                val o = raiz.optJSONObject(id) ?: continue
                val venc = LocalDate.parse(o.optString("vencimento"))
                mapa[id] = o.optInt("estagio", 0).coerceIn(0, 3) to venc
            } catch (e: Exception) { /* ignora carta malformada */ }
        }
        return mapa
    }
    fun salvarCarta(id: String, estagio: Int, vencimento: LocalDate) {
        try {
            val raiz = try {
                JSONObject(p.getString("flashcards", "{}") ?: "{}")
            } catch (e: Exception) { JSONObject() }
            raiz.put(id, JSONObject().apply {
                put("estagio", estagio.coerceIn(0, 3))
                put("vencimento", vencimento.toString())
            })
            p.edit().putString("flashcards", raiz.toString()).apply()
        } catch (e: Exception) { /* falha de escrita não derruba o app */ }
    }
}

// ---------- Flashcards: fila do dia (ficha + caderno de erros) ----------
data class Carta(val id: String, val frente: String, val verso: String,
                 val origem: String, val semana: Int)

fun montarCartas(estudo: List<TemaEstudo>, banco: List<Questao>, prefs: Prefs): List<Carta> {
    val cartas = mutableListOf<Carta>()
    estudo.forEach { tema ->
        tema.flashcards.forEachIndexed { i, c ->
            cartas.add(Carta("${tema.id}-fc-$i", c.frente, c.verso, tema.titulo, tema.semana))
        }
    }
    val idsErros = prefs.idsErros().toSet()
    val letras = listOf("A", "B", "C", "D", "E")
    banco.filter { it.id in idsErros }.forEach { q ->
        val frente = buildString {
            append(q.enunciado)
            q.alternativas.forEachIndexed { i, alt ->
                append("\n${letras.getOrElse(i) { "?" }}) $alt")
            }
        }
        val idxResp = letras.indexOf(q.resposta)
        val textoResp = q.alternativas.getOrNull(idxResp) ?: ""
        val verso = buildString {
            append("Resposta: ${q.resposta}")
            if (textoResp.isNotBlank()) append(") $textoResp")
            if (q.comentario.isNotBlank()) append("\n\n${q.comentario}")
        }
        cartas.add(Carta("erro-${q.id}", frente, verso, "Caderno de erros · ${q.tema}", 0))
    }
    return cartas.distinctBy { it.id }
}

fun filaDoDia(cartas: List<Carta>, prefs: Prefs, hoje: LocalDate = LocalDate.now()): List<Carta> {
    val estados = prefs.estadoCartas()
    val semanaAtual = semanaDoCiclo(hoje)
    val vencidas = cartas.filter { c ->
        val e = estados[c.id]; e != null && !e.second.isAfter(hoje)
    }.sortedBy { estados[it.id]?.second }
    // Cartas novas: temas da semana atual do ciclo + erros ainda sem estado.
    val novas = cartas.filter { c ->
        c.id !in estados && (c.semana == semanaAtual || c.semana == 0)
    }
    return vencidas + novas
}

fun responderCarta(prefs: Prefs, carta: Carta, sei: Boolean, hoje: LocalDate = LocalDate.now()) {
    if (!sei) {
        // Errou: zera o estágio e volta amanhã (D+1).
        prefs.salvarCarta(carta.id, 0, hoje.plusDays(1))
        return
    }
    val estagioAtual = prefs.estadoCartas()[carta.id]?.first ?: 0
    val (novoEstagio, dias) = when (estagioAtual) {
        0 -> 1 to 1L    // nova -> D+1
        1 -> 2 to 7L    // -> D+7
        else -> 3 to 30L // -> D+30 e manutenção
    }
    prefs.salvarCarta(carta.id, novoEstagio, hoje.plusDays(dias))
}

// ---------- Cronograma (ciclo de 12 semanas, sem sábado) ----------
val CICLO: List<List<String>> = listOf(
    listOf("Genética: Mendel e probabilidades", "Biologia celular e membranas", "Lei 11.892/2008 (Rede Federal/IFs)", "Bioquímica e enzimas"),
    listOf("Genética: ligação gênica e heredograma", "Metabolismo energético", "Lei 12.772/2012 + carreira EBTT", "Vírus e bactérias"),
    listOf("Botânica: morfologia e reprodução", "Fungos e protozoários", "LDB: EPT (arts. 39–42)", "Ecologia: populações"),
    listOf("Histologia animal", "Fisiologia: digestório e respiratório", "LDB: ensino médio e superior", "Evolução e especiação"),
    listOf("Embriologia e reprodução humana", "Zoologia: invertebrados", "Lei 8.112/1990", "Parasitologia e endemias"),
    listOf("Genética de populações (cálculo)", "Fisiologia: circulatório e excretor", "CF/88: administração e educação", "Imunologia e vacinas"),
    listOf("Botânica: fisiologia vegetal", "Zoologia: cordados", "EPT: fundamentos e história", "Ecologia: comunidades e ciclos"),
    listOf("Histologia vegetal e tecidos", "Sistemática e filogenia", "Currículo integrado e omnilateralidade", "Biotecnologia e biologia molecular"),
    listOf("Genética molecular e biotecnologia", "Fisiologia: nervoso e endócrino", "Avaliação: diagnóstica/formativa/somativa", "Conservação e mudanças climáticas"),
    listOf("Português normativo: regência e crase", "Microbiologia aplicada", "Inclusão, Libras, cotas, ECA", "Ensino de Ciências (CTSA, investigação)"),
    listOf("Português normativo: concordância e sintaxe", "Revisão dos erros do ciclo", "Ética, improbidade, LAI/LGPD", "Revisão dos erros do ciclo"),
    listOf("Consolidação: caderno de erros", "Consolidação: caderno de erros", "Consolidação: bloco comum", "Consolidação: caderno de erros")
)
val INICIO: LocalDate = LocalDate.of(2026, 12, 28) // segunda-feira

fun semanaDoCiclo(data: LocalDate): Int {
    val dias = ChronoUnit.DAYS.between(INICIO, data)
    if (dias < 0) return 1
    return ((dias / 7) % 12).toInt() + 1
}

enum class TipoTarefa { TEORIA, SIMULADO, CORRECAO, REVISAO, ESCRITA, DESCANSO, OUTRO }
data class Tarefa(val titulo: String, val detalhe: String, val duracao: String, val tipo: TipoTarefa)

fun tarefasDoDia(data: LocalDate): List<Tarefa> {
    // Antes do início do ciclo não há plano de estudo: descanso (Natal,
    // sábado guardado e contagem para a segunda de abertura).
    if (data.isBefore(INICIO)) {
        return when {
            data.dayOfWeek == DayOfWeek.SATURDAY -> listOf(
                Tarefa("Sábado guardado", "Sem estudo. Feliz sábado!", "dia todo", TipoTarefa.DESCANSO))
            data.monthValue == 12 && data.dayOfMonth == 25 -> listOf(
                Tarefa("Natal", "Descanso. Feliz Natal!", "dia todo", TipoTarefa.DESCANSO))
            else -> listOf(
                Tarefa("Descanso antes do ciclo", "O ciclo começa segunda, 28 de dezembro",
                    "dia todo", TipoTarefa.DESCANSO))
        }
    }
    val sem = semanaDoCiclo(data)
    return when (data.dayOfWeek) {
        DayOfWeek.SATURDAY -> listOf(
            Tarefa("Sábado guardado", "Sem estudo. Feliz sábado!", "dia todo", TipoTarefa.DESCANSO))
        DayOfWeek.SUNDAY -> listOf(
            Tarefa("Data Science", "Compromisso fixo da manhã", "9h–11h", TipoTarefa.OUTRO),
            Tarefa("Simulado completo ou erros", "60 questões (quinzenal) ou revisão do caderno", "tarde", TipoTarefa.SIMULADO),
            Tarefa("Planejar a semana", "Conferir o histórico por tema", "15 min", TipoTarefa.REVISAO))
        DayOfWeek.FRIDAY -> listOf(
            Tarefa("Discursiva de EPT", "30–40 linhas, tema sorteado", "1h30", TipoTarefa.ESCRITA),
            Tarefa("Simulado diário", "20 questões no app", "40 min", TipoTarefa.SIMULADO),
            Tarefa("Correção comentada", "Anotar o porquê de cada erro", "40 min", TipoTarefa.CORRECAO),
            Tarefa("Revisão espaçada", "D+1, D+7 e D+30", "25 min", TipoTarefa.REVISAO))
        else -> {
            val idx = when (data.dayOfWeek) {
                DayOfWeek.MONDAY -> 0; DayOfWeek.TUESDAY -> 1
                DayOfWeek.WEDNESDAY -> 2; else -> 3
            }
            listOf(
                Tarefa(CICLO[sem - 1][idx], "Teoria + resumo de 1 página", "1h30", TipoTarefa.TEORIA),
                Tarefa("Simulado diário", "20 questões no app", "40 min", TipoTarefa.SIMULADO),
                Tarefa("Correção comentada", "Anotar o porquê de cada erro", "40 min", TipoTarefa.CORRECAO),
                Tarefa("Revisão espaçada", "D+1, D+7 e D+30", "25 min", TipoTarefa.REVISAO))
        }
    }
}

fun temaDoDia(data: LocalDate): String = tarefasDoDia(data).first().titulo

// ---------- Seleção de questões ----------
val TEMAS_FRACOS = listOf("genética", "botânica", "histologia", "embriologia", "fungos", "protozoários", "reprodução humana", "regência")

fun selecionar(banco: List<Questao>, prefs: Prefs, diario: Boolean): List<Questao> {
    val respondidas = prefs.idsRespondidas()
    val rnd = Random(LocalDate.now().toEpochDay() * 31 + if (diario) 7 else 13)
    fun pick(filtro: (Questao) -> Boolean, n: Int): List<Questao> {
        val pool = banco.filter(filtro)
        val novas = pool.filter { it.id !in respondidas }
        val fracas = novas.filter { q -> TEMAS_FRACOS.any { it in q.tema.lowercase() } }
        val resto = (novas - fracas.toSet()).shuffled(rnd)
        val usadas = pool.filter { it.id in respondidas }.shuffled(rnd)
        return (fracas.shuffled(rnd) + resto + usadas).take(n)
    }
    return if (diario) {
        pick({ it.disciplina == "Biologia" && it.origem == "real" }, 9) +
        pick({ it.disciplina == "Biologia" && it.origem == "treino" }, 3) +
        pick({ it.disciplina == "Língua Portuguesa" }, 3) +
        pick({ it.disciplina.startsWith("Legislação") }, 2) +
        pick({ it.disciplina == "Conhecimentos Pedagógicos" }, 3)
    } else {
        pick({ it.disciplina == "Língua Portuguesa" }, 10) +
        pick({ it.disciplina.startsWith("Legislação") }, 10) +
        pick({ it.disciplina == "Conhecimentos Pedagógicos" }, 10) +
        pick({ it.disciplina == "Biologia" }, 30)
    }.shuffled(rnd)
}

// ---------- Tokens de design (Material 3, guia do Doutor Bioquim) ----------
// Escala fechada base 4/8: nenhum espaçamento fora dela. Margem lateral
// 16dp no celular, 24dp no tablet; alvo de toque mínimo de 48dp.
private object Espaco {
    val xs = 4.dp; val sm = 8.dp; val md = 12.dp; val lg = 16.dp
    val xl = 24.dp; val xxl = 32.dp; val xxxl = 48.dp; val xxxxl = 64.dp
    val margemCelular = 16.dp; val margemTablet = 24.dp
    val toqueMin = 48.dp
}
// Raios Material 3: extraSmall 4, small 8, medium 12, large 16, extraLarge 28.
private object Raio {
    val extraSmall = 4.dp; val small = 8.dp; val medium = 12.dp
    val large = 16.dp; val extraLarge = 28.dp
}

// ---------- Tema (clean, identidade verde/dourado) ----------
private val Verde = Color(0xFF14532D)
private val VerdeVivo = Color(0xFF0D7A4A)
private val Petroleo = Color(0xFF0F4C5C)
private val Dourado = Color(0xFFC9A961)
private val esquemaClaro = lightColorScheme(
    primary = Verde, onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEBDD), onPrimaryContainer = Color(0xFF0E3A20),
    secondary = Petroleo, onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDE9EC), onSecondaryContainer = Color(0xFF0B3542),
    tertiary = Color(0xFF8A6D2F), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF3E8CC), onTertiaryContainer = Color(0xFF4A3A12),
    background = Color(0xFFFAFAF7), onBackground = Color(0xFF1C1C1A),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF1C1C1A),
    surfaceVariant = Color(0xFFF1F0EB), onSurfaceVariant = Color(0xFF5F5F5A),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF6F5F1),
    surfaceContainer = Color(0xFFF1F0EB), surfaceContainerHigh = Color(0xFFEAE8E1),
    surfaceContainerHighest = Color(0xFFE3E1D8),
    surfaceBright = Color(0xFFFFFFFF), surfaceDim = Color(0xFFEDEBE4),
    outline = Color(0xFFC9C7BC), outlineVariant = Color(0xFFE0DED4),
    error = Color(0xFFB3261E), onError = Color.White,
    errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B),
    inverseSurface = Color(0xFF2E2E2B), inverseOnSurface = Color(0xFFF4F3EE),
    inversePrimary = Color(0xFF9FD3AC), scrim = Color.Black)
private val esquemaEscuro = darkColorScheme(
    primary = Color(0xFF9FD3AC), onPrimary = Color(0xFF0B2E1A),
    primaryContainer = Color(0xFF1E4630), onPrimaryContainer = Color(0xFFDCEBDD),
    secondary = Color(0xFF9CC6D4), onSecondary = Color(0xFF0B3542),
    secondaryContainer = Color(0xFF1E4250), onSecondaryContainer = Color(0xFFDDE9EC),
    tertiary = Dourado, onTertiary = Color(0xFF3A2D0C),
    tertiaryContainer = Color(0xFF4A3A12), onTertiaryContainer = Color(0xFFF3E8CC),
    background = Color(0xFF111311), onBackground = Color(0xFFE8E8E2),
    surface = Color(0xFF171917), onSurface = Color(0xFFE8E8E2),
    surfaceVariant = Color(0xFF22251F), onSurfaceVariant = Color(0xFFB9BAB0),
    surfaceContainerLowest = Color(0xFF0D0F0D), surfaceContainerLow = Color(0xFF171917),
    surfaceContainer = Color(0xFF1D201C), surfaceContainerHigh = Color(0xFF262924),
    surfaceContainerHighest = Color(0xFF30332E),
    surfaceBright = Color(0xFF2B2E29), surfaceDim = Color(0xFF111311),
    outline = Color(0xFF4A4D45), outlineVariant = Color(0xFF33362F),
    error = Color(0xFFF2B8B5), onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18), onErrorContainer = Color(0xFFF9DEDC),
    inverseSurface = Color(0xFFE8E8E2), inverseOnSurface = Color(0xFF2E2E2B),
    inversePrimary = Verde, scrim = Color.Black)

private val tipografia = Typography(
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium))

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val prefs = remember { Prefs(this) }
            var tema by remember { mutableStateOf(prefs.getTema()) }
            val escuro = when (tema) { "escuro" -> true; "claro" -> false; else -> isSystemInDarkTheme() }
            MaterialTheme(
                colorScheme = if (escuro) esquemaEscuro else esquemaClaro,
                typography = tipografia,
                shapes = Shapes(
                    extraSmall = RoundedCornerShape(Raio.extraSmall),
                    small = RoundedCornerShape(Raio.small),
                    medium = RoundedCornerShape(Raio.medium),
                    large = RoundedCornerShape(Raio.large),
                    extraLarge = RoundedCornerShape(Raio.extraLarge))
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    App(tema) { novo -> tema = novo; prefs.setTema(novo) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(tema: String, mudarTema: (String) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val banco = remember { carregarBanco(ctx) }
    val estudo = remember { carregarEstudo(ctx) }
    val prefs = remember { Prefs(ctx) }
    var aba by remember { mutableStateOf(0) }
    var sessao by remember { mutableStateOf<List<Questao>?>(null) }
    var tituloSessao by remember { mutableStateOf("") }
    var temaAberto by remember { mutableStateOf<String?>(null) }
    var mostrarFila by remember { mutableStateOf(false) }
    fun iniciar(qs: List<Questao>, t: String) {
        if (qs.isEmpty()) return
        sessao = qs; tituloSessao = t
    }
    fun abrirTemaPorTitulo(titulo: String) {
        temaAberto = estudo.firstOrNull { it.titulo == titulo }?.id
        mostrarFila = false; aba = 1
    }
    fun abrirFila() { mostrarFila = true; aba = 1 }
    // Recalcula ao trocar de aba/sessão para refletir respostas e erros novos.
    val cartasHoje = remember(aba, sessao) {
        filaDoDia(montarCartas(estudo, banco, prefs), prefs).size
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val largura = if (maxWidth > 760.dp) 760.dp else maxWidth
        val margem = if (maxWidth >= 600.dp) Espaco.margemTablet else Espaco.margemCelular
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Scaffold(
                modifier = Modifier.width(largura).fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    TopAppBar(
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(40.dp).clip(RoundedCornerShape(Raio.medium))
                                    .background(Color(0xFF0D543A)),
                                    contentAlignment = Alignment.Center) {
                                    Image(
                                        painter = painterResource(R.mipmap.ic_launcher_foreground),
                                        contentDescription = null,
                                        modifier = Modifier.size(40.dp))
                                }
                                Spacer(Modifier.width(Espaco.md))
                                Column {
                                    Text("EBTT Estudos", style = MaterialTheme.typography.titleLarge,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("Biologia · IF Baiano / IFBA",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        },
                        actions = { SeletorTema(tema, mudarTema) },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background))
                },
                bottomBar = {
                    if (sessao == null) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp) {
                            val abas = listOf(
                                Triple("Hoje", Icons.Filled.Today, 0),
                                Triple("Estudar", Icons.Filled.School, 1),
                                Triple("Simulado", Icons.Filled.Quiz, 2),
                                Triple("Histórico", Icons.Filled.BarChart, 3),
                                Triple("Erros", Icons.Filled.MenuBook, 4))
                            abas.forEach { (rotulo, icone, i) ->
                                NavigationBarItem(
                                    selected = aba == i, onClick = { aba = i },
                                    icon = { Icon(icone, rotulo) }, label = { Text(rotulo) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant))
                            }
                        }
                    }
                }
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    val s = sessao
                    if (banco.isEmpty()) {
                        EstadoVazio(Icons.Filled.MenuBook, "Banco não carregado",
                            "Não consegui carregar o banco de questões. Reinstale o app; " +
                            "se persistir, me avise.", "Entendi") { }
                    } else if (s != null) {
                        Quiz(s, tituloSessao, prefs, margem) { sessao = null }
                    } else when (aba) {
                        0 -> TelaHoje(prefs, margem, cartasHoje,
                            comecarDiario = { iniciar(selecionar(banco, prefs, true), "Simulado diário") },
                            abrirTema = ::abrirTemaPorTitulo, abrirFila = ::abrirFila,
                            irEstudar = { temaAberto = null; mostrarFila = false; aba = 1 })
                        1 -> TelaEstudar(estudo, banco, prefs, margem, temaAberto, mostrarFila,
                            abrirTema = { id -> temaAberto = id; mostrarFila = false },
                            voltarLista = { temaAberto = null; mostrarFila = false },
                            abrirFila = ::abrirFila)
                        2 -> TelaSimulado(banco, prefs, margem, ::iniciar)
                        3 -> TelaHistorico(prefs, margem) { aba = 2 }
                        else -> TelaErros(banco, prefs, margem, ::iniciar) { aba = 2 }
                    }
                }
            }
        }
    }
}

// ---------- Componentes ----------
@Composable
fun Cartao(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null,
           conteudo: @Composable ColumnScope.() -> Unit) {
    val cores = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    if (onClick != null) {
        Card(onClick = onClick, modifier = modifier, shape = MaterialTheme.shapes.large,
            colors = cores, elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
            Column(Modifier.padding(Espaco.lg), content = conteudo)
        }
    } else {
        Card(modifier = modifier, shape = MaterialTheme.shapes.large, colors = cores,
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
            Column(Modifier.padding(Espaco.lg), content = conteudo)
        }
    }
}

@Composable
fun IconeCirculo(icone: ImageVector, fundo: Color, tinta: Color, tamanho: Int = 48) {
    Box(Modifier.size(tamanho.dp).clip(CircleShape).background(fundo),
        contentAlignment = Alignment.Center) {
        Icon(icone, null, tint = tinta, modifier = Modifier.size((tamanho / 2).dp))
    }
}

@Composable
fun ChipPill(texto: String, selecionado: Boolean = false, onClick: (() -> Unit)? = null) {
    val fundo = if (selecionado) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent
    val cor = if (selecionado) MaterialTheme.colorScheme.onSurface
              else MaterialTheme.colorScheme.onSurfaceVariant
    Box(Modifier.heightIn(min = Espaco.toqueMin).clip(CircleShape).background(fundo)
        .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
        .padding(horizontal = Espaco.lg, vertical = Espaco.md),
        contentAlignment = Alignment.Center) {
        Text(texto, style = MaterialTheme.typography.labelLarge, color = cor, maxLines = 1)
    }
}

@Composable
fun BotaoPrimario(texto: String, icone: ImageVector, onClick: () -> Unit,
                  modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 56.dp),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp)) {
        Icon(icone, null, Modifier.size(20.dp))
        Spacer(Modifier.width(Espaco.sm))
        Text(texto, style = MaterialTheme.typography.titleSmall, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun EstadoVazio(icone: ImageVector, titulo: String, frase: String,
                textoBotao: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = Espaco.xxl, vertical = Espaco.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        IconeCirculo(icone, MaterialTheme.colorScheme.surfaceContainer,
            MaterialTheme.colorScheme.onSurfaceVariant, 64)
        Spacer(Modifier.height(Espaco.xl))
        Text(titulo, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Espaco.sm))
        Text(frase, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(Espaco.xl))
        BotaoPrimario(textoBotao, Icons.Filled.PlayArrow, onClick)
    }
}

@Composable
fun TituloSecao(texto: String) {
    Text(texto, style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = Espaco.sm, bottom = Espaco.xs))
}

// ---------- Aba Hoje ----------
private val fmtDia = DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", Locale("pt", "BR"))
private val fmtCurto = DateTimeFormatter.ofPattern("d 'de' MMM", Locale("pt", "BR"))
private fun nomeDia(d: LocalDate): String = when (d.dayOfWeek) {
    DayOfWeek.MONDAY -> "segunda"; DayOfWeek.TUESDAY -> "terça"; DayOfWeek.WEDNESDAY -> "quarta"
    DayOfWeek.THURSDAY -> "quinta"; DayOfWeek.FRIDAY -> "sexta"; DayOfWeek.SATURDAY -> "sábado"
    DayOfWeek.SUNDAY -> "domingo"
}
private fun iconeTarefa(t: TipoTarefa): ImageVector = when (t) {
    TipoTarefa.TEORIA -> Icons.Filled.MenuBook
    TipoTarefa.SIMULADO -> Icons.Filled.Quiz
    TipoTarefa.CORRECAO -> Icons.Filled.FactCheck
    TipoTarefa.REVISAO -> Icons.Filled.Refresh
    TipoTarefa.ESCRITA -> Icons.Filled.EditNote
    TipoTarefa.DESCANSO -> Icons.Filled.Weekend
    TipoTarefa.OUTRO -> Icons.Filled.Code
}

@Composable
fun TelaHoje(prefs: Prefs, margem: Dp, cartasHoje: Int, comecarDiario: () -> Unit,
             abrirTema: (String) -> Unit, abrirFila: () -> Unit, irEstudar: () -> Unit) {
    val hoje = LocalDate.now()
    val tarefas = tarefasDoDia(hoje)
    val preCiclo = hoje.isBefore(INICIO)
    var refresh by remember { mutableStateOf(0) }
    val feitas = remember(refresh) {
        tarefas.count { prefs.getBool("check-$hoje-${it.titulo}") }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = margem, vertical = Espaco.lg),
        verticalArrangement = Arrangement.spacedBy(Espaco.md)) {
        item {
            Text(fmtDia.format(hoje).replaceFirstChar { it.uppercase() },
                style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(Espaco.xs))
            Text(if (preCiclo) "Descanso antes do ciclo · foco na objetiva"
                 else "Semana ${semanaDoCiclo(hoje)} de 12 do ciclo · foco na objetiva",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(Espaco.lg))
            if (preCiclo) {
                val faltam = ChronoUnit.DAYS.between(hoje, INICIO)
                Card(shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                    Column(
                        Modifier.clip(MaterialTheme.shapes.extraLarge)
                            .background(Brush.linearGradient(
                                listOf(Color(0xFF14532D), Color(0xFF0F4C5C))))
                            .padding(Espaco.xl)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconeCirculo(Icons.Filled.Weekend,
                                Color.White.copy(alpha = 0.16f), Color.White)
                            Spacer(Modifier.width(Espaco.lg))
                            Column(Modifier.weight(1f)) {
                                Text("Ciclo começa segunda, 28 de dezembro", color = Color.White,
                                    style = MaterialTheme.typography.titleLarge)
                                Text(when {
                                    faltam <= 1L -> "É amanhã. Hoje é descanso."
                                    else -> "Faltam $faltam dias. Natal e sábado são descanso."
                                }, color = Color.White.copy(alpha = 0.82f),
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Spacer(Modifier.height(Espaco.lg))
                        Button(onClick = irEstudar,
                            Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White,
                                contentColor = Color(0xFF14532D))) {
                            Icon(Icons.Filled.School, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(Espaco.sm))
                            Text("Conhecer a Semana 1", style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
                Spacer(Modifier.height(Espaco.sm))
            }
            // Cartão principal: simulado do dia em 1 toque (só com o ciclo aberto)
            if (!preCiclo) Card(shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                Column(
                    Modifier.clip(MaterialTheme.shapes.extraLarge)
                        .background(Brush.linearGradient(
                            listOf(Color(0xFF14532D), Color(0xFF0F4C5C))))
                        .padding(Espaco.xl)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconeCirculo(Icons.Filled.Quiz, Color.White.copy(alpha = 0.16f), Color.White)
                        Spacer(Modifier.width(Espaco.lg))
                        Column(Modifier.weight(1f)) {
                            Text("Simulado diário", color = Color.White,
                                style = MaterialTheme.typography.titleLarge, maxLines = 1)
                            Text("20 questões · meta de 40 min",
                                color = Color.White.copy(alpha = 0.82f),
                                style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(Espaco.lg))
                    Button(onClick = comecarDiario, Modifier.fillMaxWidth().heightIn(min = 56.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White,
                            contentColor = Color(0xFF14532D))) {
                        Icon(Icons.Filled.PlayArrow, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(Espaco.sm))
                        Text("Começar agora", style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
            Spacer(Modifier.height(Espaco.sm))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TituloSecao("Plano de hoje")
                Spacer(Modifier.weight(1f))
                Text("$feitas de ${tarefas.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(Espaco.sm))
            if (feitas == 0) {
                // Progresso zero: só a trilha, sem ponto/resíduo no fim.
                Box(Modifier.fillMaxWidth().height(Espaco.sm).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh))
            } else {
                LinearProgressIndicator(
                    progress = { feitas.toFloat() / tarefas.size },
                    modifier = Modifier.fillMaxWidth().height(Espaco.sm).clip(CircleShape),
                    color = VerdeVivo, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    strokeCap = StrokeCap.Round)
            }
            Spacer(Modifier.height(Espaco.sm))
        }
        items(tarefas) { tarefa ->
            val chave = "check-$hoje-${tarefa.titulo}"
            var feito by remember(refresh, chave) { mutableStateOf(prefs.getBool(chave)) }
            // Corpo do cartão abre a ação; círculo só marca feito (toques separados).
            val acaoCorpo: () -> Unit = when (tarefa.tipo) {
                TipoTarefa.TEORIA -> ({ abrirTema(tarefa.titulo) })
                TipoTarefa.REVISAO -> abrirFila
                TipoTarefa.SIMULADO -> comecarDiario
                else -> ({ feito = !feito; prefs.setBool(chave, feito); refresh++ })
            }
            Cartao(Modifier.fillMaxWidth(), onClick = acaoCorpo) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconeCirculo(iconeTarefa(tarefa.tipo),
                        if (feito) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surface,
                        if (feito) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(Espaco.lg))
                    Column(Modifier.weight(1f)) {
                        Text(tarefa.titulo, style = MaterialTheme.typography.titleSmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            textDecoration = if (feito) TextDecoration.LineThrough else null,
                            color = if (feito) MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.onSurface)
                        Text(when (tarefa.tipo) {
                                TipoTarefa.TEORIA -> "Toque para abrir a ficha · ${tarefa.duracao}"
                                TipoTarefa.REVISAO ->
                                    "$cartasHoje ${if (cartasHoje == 1) "carta" else "cartas"} para hoje · D+1, D+7 e D+30"
                                else -> "${tarefa.detalhe} · ${tarefa.duracao}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(Espaco.sm))
                    IconButton(onClick = {
                        feito = !feito; prefs.setBool(chave, feito); refresh++
                    }, modifier = Modifier.size(Espaco.toqueMin)) {
                        Icon(if (feito) Icons.Filled.CheckCircle
                             else Icons.Filled.RadioButtonUnchecked,
                            if (feito) "Desmarcar" else "Marcar como feito",
                            tint = if (feito) VerdeVivo else MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(28.dp))
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(Espaco.md))
            TituloSecao("Próximos dias")
        }
        items((1..6).toList()) { d ->
            val dia = hoje.plusDays(d.toLong())
            val sabado = dia.dayOfWeek == DayOfWeek.SATURDAY || dia.isBefore(INICIO)
            Row(Modifier.fillMaxWidth().heightIn(min = Espaco.toqueMin).padding(vertical = Espaco.xs),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(80.dp)) {
                    Column {
                        Text(nomeDia(dia), style = MaterialTheme.typography.titleSmall,
                            color = if (sabado) MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.onSurface)
                        Text(fmtCurto.format(dia), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Icon(if (sabado) Icons.Filled.Weekend else Icons.Filled.MenuBook, null,
                    Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(Espaco.md))
                Text(temaDoDia(dia), style = MaterialTheme.typography.bodyMedium,
                    color = if (sabado) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
            }
        }
        item { Spacer(Modifier.height(Espaco.lg)) }
    }
}

// ---------- Aba Estudar (ficha nativa + flashcards + vídeos + PDF) ----------
@Composable
fun TelaEstudar(estudo: List<TemaEstudo>, banco: List<Questao>, prefs: Prefs, margem: Dp,
                temaAberto: String?, mostrarFila: Boolean,
                abrirTema: (String) -> Unit, voltarLista: () -> Unit, abrirFila: () -> Unit) {
    if (mostrarFila) {
        TelaFlashcards(estudo, banco, prefs, margem, voltarLista)
        return
    }
    val tema = estudo.firstOrNull { it.id == temaAberto }
    if (tema != null) {
        TelaFicha(tema, prefs, margem, voltarLista, abrirFila)
        return
    }
    // Sem remember: reflete cartas respondidas ao voltar da fila.
    val cartasHoje = filaDoDia(montarCartas(estudo, banco, prefs), prefs).size
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = margem, vertical = Espaco.lg),
        verticalArrangement = Arrangement.spacedBy(Espaco.md)) {
        item {
            Text("Estudar", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(Espaco.xs))
            Text("Fichas no padrão cobrado pela maioria dos editais EBTT de IF, " +
                "com flashcards e videoaulas por tema.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(Espaco.lg))
            Cartao(Modifier.fillMaxWidth(), onClick = abrirFila) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconeCirculo(Icons.Filled.Style, MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.onPrimaryContainer)
                    Spacer(Modifier.width(Espaco.lg))
                    Column(Modifier.weight(1f)) {
                        Text("Flashcards de hoje", style = MaterialTheme.typography.titleMedium)
                        Text(if (cartasHoje == 0) "Nenhuma carta vencendo hoje."
                             else "$cartasHoje ${if (cartasHoje == 1) "carta" else "cartas"} na fila · D+1, D+7 e D+30",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Filled.ArrowForward, "Abrir fila de flashcards",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(Espaco.sm))
        }
        if (estudo.isEmpty()) {
            item {
                Cartao(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconeCirculo(Icons.Filled.MenuBook,
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                            MaterialTheme.colorScheme.onSurfaceVariant, 64)
                        Spacer(Modifier.width(Espaco.lg))
                        Column(Modifier.weight(1f)) {
                            Text("Material não carregado",
                                style = MaterialTheme.typography.titleMedium)
                            Text("Não consegui ler as fichas de estudo. Os flashcards " +
                                "do caderno de erros continuam na fila acima.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        } else {
            item { TituloSecao("Semana 1 · fichas disponíveis") }
            items(estudo) { t ->
                Cartao(Modifier.fillMaxWidth(), onClick = { abrirTema(t.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconeCirculo(Icons.Filled.MenuBook, MaterialTheme.colorScheme.surface,
                            MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(Espaco.lg))
                        Column(Modifier.weight(1f)) {
                            Text(t.titulo, style = MaterialTheme.typography.titleSmall,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${t.disciplina} · ${t.flashcards.size} flashcards · " +
                                "${t.videos.size} videoaulas",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Filled.ArrowForward, "Abrir ficha",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(Espaco.sm))
            TituloSecao("Próximas semanas")
            Text("Fichas entram em lotes semanais, no mesmo padrão. Sem ficha falsa.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items((2..12).toList()) { sem ->
            Row(Modifier.fillMaxWidth().heightIn(min = Espaco.toqueMin)
                .padding(vertical = Espaco.xs), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(80.dp)) {
                    Text("Semana $sem", style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(CICLO[sem - 1].joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                Spacer(Modifier.width(Espaco.sm))
                Box(Modifier.clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = Espaco.md, vertical = Espaco.sm)) {
                    Text("em breve", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { Spacer(Modifier.height(Espaco.lg)) }
    }
}

// ---------- Camada visual de aprendizagem (v1.4.0) ----------
// Figuras, infográficos e tabelas produzidos em código próprio, em estilo
// de ilustração científica limpa (referência BioRender/Flaticon), sem asset
// externo: rótulos exatos em PT-BR, paleta do app e mesma figura na ficha
// nativa e no PDF. Nada de conta/assinatura/marca d'água de terceiros.
data class TabelaEstudo(
    val titulo: String, val cabecalho: List<String>,
    val linhas: List<List<String>>, val nota: String = ""
)
data class FerramentasTema(
    val figuraTitulo: String, val figuraLegenda: String, val figuraDescricao: String,
    val mnemonico: String, val feynman: List<String>, val mapa: List<String>
)

fun tabelasDoTema(id: String): List<TabelaEstudo> = when (id) {
    "s1-genetica-mendel" -> listOf(
        TabelaEstudo(
            "1ª lei × 2ª lei de Mendel",
            listOf("Critério", "1ª lei (segregação)", "2ª lei (segregação independente)"),
            listOf(
                listOf("O que separa", "Alelos de um mesmo gene", "Genes em cromossomos diferentes (ou longe no mesmo)"),
                listOf("Unidade da conta", "Um caráter por vez", "Dois ou mais caracteres juntos"),
                listOf("Cruzamento típico", "Aa × Aa", "AaBb × AaBb"),
                listOf("Proporção fenotípica", "3 : 1", "9 : 3 : 3 : 1"),
                listOf("Pergunta da banca", "Probabilidade de um genótipo/fenótipo", "Combinar probabilidades com E (×) e OU (+)"),
                listOf("Limite", "Dominância completa é o caso clássico", "Não vale para genes ligados (linkage) próximos")
            ),
            "Se os genes estão ligados no mesmo cromossomo e perto, a 2ª lei falha: entram recombinação e frequência de crossing-over."
        ),
        TabelaEstudo(
            "Proporções clássicas e quando usar",
            listOf("Proporção", "Cruzamento", "Leitura rápida"),
            listOf(
                listOf("3 : 1", "Aa × Aa", "Fenótipos com dominância completa (F2)"),
                listOf("1 : 2 : 1", "Aa × Aa", "Genótipos AA : Aa : aa; fenótipos se dominância incompleta"),
                listOf("9 : 3 : 3 : 1", "AaBb × AaBb", "Fenótipos na segregação independente"),
                listOf("1 : 1", "Aa × aa", "Cruzamento-teste de um gene"),
                listOf("1 : 1 : 1 : 1", "AaBb × aabb", "Cruzamento-teste de dois genes independentes"),
                listOf("2 : 1", "Aa × Aa (letal)", "Um genótipo morre: some uma classe da conta")
            ),
            "Probabilidade condicional clássica: filho de Aa × Aa com fenótipo dominante é Aa com chance 2/3, não 1/2."
        )
    )
    "s1-biologia-celular" -> listOf(
        TabelaEstudo(
            "Junções celulares: tipo × função × exemplo",
            listOf("Junção", "Função", "Exemplo"),
            listOf(
                listOf("Ocludente (tight)", "Veda o espaço entre células; barreira seletiva", "Epitélio do intestino"),
                listOf("Aderente", "Ancoragem ligada a filamentos de actina", "Epitélios em geral"),
                listOf("Desmossomo", "Resistência mecânica, ligado a filamentos intermediários", "Pele e músculo cardíaco"),
                listOf("Hemidesmossomo", "Prende a célula à lâmina basal", "Epiderme sobre a derme"),
                listOf("Comunicante (gap)", "Canais para íons e moléculas pequenas; acopla células", "Coração e músculo liso")
            ),
            "Frase-âncora: ocludente veda, desmossomo segura, gap conversa."
        ),
        TabelaEstudo(
            "Transporte pela membrana",
            listOf("Tipo", "Gasto de ATP", "Sentido", "Exemplo"),
            listOf(
                listOf("Difusão simples", "Não", "A favor do gradiente", "O2, CO2, moléculas lipossolúveis"),
                listOf("Difusão facilitada", "Não", "A favor do gradiente", "Glicose via transportador; íons via canal"),
                listOf("Osmose", "Não", "Água para o meio hipertônico", "Hemácia murcha em meio hipertônico"),
                listOf("Ativo primário", "Sim, direto", "Contra o gradiente", "Bomba de Na+/K+"),
                listOf("Ativo secundário", "Indireto (gradiente)", "Contra o gradiente", "Cotransporte Na+/glicose"),
                listOf("Endo/exocitose", "Sim", "Vesículas", "Fagocitose; secreção de insulina")
            )
        ),
        TabelaEstudo(
            "Organelas em uma linha",
            listOf("Organela", "Função que a banca cobra"),
            listOf(
                listOf("Mitocôndria", "Respiração celular e produção de ATP; DNA e ribossomos próprios"),
                listOf("Retículo endoplasmático rugoso", "Síntese de proteínas de secreção e de membrana"),
                listOf("Retículo endoplasmático liso", "Lipídios, detoxificação e armazenamento de Ca2+"),
                listOf("Complexo de Golgi", "Modifica, empacota e endereça proteínas e lipídios"),
                listOf("Lisossomo", "Digestão intracelular com enzimas ácidas"),
                listOf("Peroxissomo", "Oxidações e quebra do peróxido de hidrogênio (catalase)"),
                listOf("Ribossomo", "Síntese de proteínas; sem membrana"),
                listOf("Núcleo", "DNA, transcrição e controle da expressão gênica")
            )
        )
    )
    "s1-lei-11892" -> listOf(
        TabelaEstudo(
            "Finalidades (art. 6º) × Objetivos (art. 7º)",
            listOf("Finalidades — art. 6º (missão)", "Objetivos — art. 7º (oferta)"),
            listOf(
                listOf("Ofertar educação profissional e tecnológica em todos os níveis e modalidades", "Ministrar educação profissional técnica de nível médio, prioritariamente integrada"),
                listOf("Desenvolver a EPT como processo educativo e investigativo", "Ministrar, no nível superior: tecnologia, licenciatura, bacharelado e engenharia"),
                listOf("Promover integração e verticalização da educação básica à superior", "Ministrar cursos de formação inicial e continuada de trabalhadores"),
                listOf("Constituir-se em centro de excelência no ensino de ciências", "Realizar pesquisas aplicadas e estimular o desenvolvimento de soluções"),
                listOf("Desenvolver extensão e divulgação científica e tecnológica", "Desenvolver atividades de extensão com a comunidade"),
                listOf("Promover produção e transferência de tecnologias sociais", "Estimular geração de trabalho e renda e emancipação do cidadão")
            ),
            "A troca fina da banca: finalidade é missão ampla (promover, constituir-se, desenvolver); objetivo é oferta concreta (ministrar curso). Item que troca o verbo troca o artigo."
        ),
        TabelaEstudo(
            "Percentuais do art. 8º: mínimos, não tetos",
            listOf("Oferta", "Mínimo de vagas", "Observação"),
            listOf(
                listOf("Educação profissional técnica de nível médio", "50%", "Prioritariamente na forma integrada ao ensino médio"),
                listOf("Licenciatura e formação de professores", "20%", "Formação de docentes, sobretudo para a educação básica"),
                listOf("Demais ofertas (superior, FIC, pós)", "Sem percentual fixo", "A lei não fixa um terceiro percentual: não invente 30%")
            ),
            "Os percentuais são pisos de garantia da oferta. Alternativa que trata 50% e 20% como teto ou soma obrigatória de 100% está errada."
        )
    )
    "s1-bioquimica-enzimas" -> listOf(
        TabelaEstudo(
            "Inibição e regulação: Km, Vmax e onde liga",
            listOf("Tipo", "Liga onde", "Km", "Vmax", "Excesso de substrato vence?"),
            listOf(
                listOf("Competitiva", "Sítio ativo (compete com o substrato)", "Aumenta", "Não muda", "Sim"),
                listOf("Não competitiva", "Outro sítio da enzima", "Não muda", "Diminui", "Não"),
                listOf("Alostérica (regulador)", "Sítio alostérico", "Varia", "Varia", "Depende; curva sigmoide")
            ),
            "Km baixo = alta afinidade. Na competitiva, precisa de mais substrato para chegar à metade da Vmax: o Km aparente sobe."
        ),
        TabelaEstudo(
            "Fatores que afetam a velocidade da reação",
            listOf("Fator", "Efeito", "Pegadinha"),
            listOf(
                listOf("Concentração de substrato [S]", "Sobe até saturar a enzima (platô na Vmax)", "Depois da saturação, mais substrato não acelera"),
                listOf("Concentração de enzima [E]", "Velocidade proporcional, com substrato em excesso", "Sem substrato suficiente, o efeito some"),
                listOf("Temperatura", "Sobe até o ótimo; depois desnatura", "Calor extremo não é inibição: é perda de estrutura"),
                listOf("pH", "Cada enzima tem pH ótimo próprio", "Pepsina é ácida; tripsina, alcalina"),
                listOf("Inibidores", "Reduzem a atividade (ver tabela acima)", "Competitivo se vence com substrato; não competitivo, não"),
                listOf("Cofatores e coenzimas", "Sem eles, apoenzima não vira holoenzima ativa", "Vitamina pode ser precursora de coenzima")
            )
        )
    )
    else -> emptyList()
}

fun ferramentasDoTema(id: String): FerramentasTema? = when (id) {
    "s1-genetica-mendel" -> FerramentasTema(
        figuraTitulo = "Figura: quadro de Punnett AaBb × AaBb",
        figuraLegenda = "O que olhar: cada cor é uma classe fenotípica. Conte as casas: 9 verdes (A_B_), 3 douradas (A_bb), 3 petróleo (aaB_) e 1 cinza (aabb). É a proporção 9:3:3:1 nascendo da grade.",
        figuraDescricao = "Grade de Punnett de quatro por quatro do cruzamento entre dois diíbridos, com gametas AB, Ab, aB e ab nas bordas e genótipos coloridos por classe fenotípica nas proporções nove, três, três e um.",
        mnemonico = "E multiplica, OU soma. E a condicional que mais cai: dominante filho de Aa × Aa é Aa com chance 2/3.",
        feynman = listOf(
            "Cada pai passa só um alelo de cada gene para o filho, como quem sorteia uma carta de cada par.",
            "Se os genes moram em cromossomos diferentes, o sorteio de um não interfere no sorteio do outro.",
            "Por isso a conta de dois genes é multiplicar as chances de cada um, e a grade 9:3:3:1 é só essa multiplicação desenhada."
        ),
        mapa = listOf("Alelos se separam na meiose", "Gametas com um alelo de cada gene", "Probabilidade: E multiplica, OU soma", "9:3:3:1 na segregação independente", "Pegadinha: linkage quebra a independência")
    )
    "s1-biologia-celular" -> FerramentasTema(
        figuraTitulo = "Figura: membrana em mosaico fluido",
        figuraLegenda = "O que olhar: a bicamada é a parede; proteínas integrais atravessam e funcionam como portas; colesterol regula a fluidez entre as caudas; o glicocálix, por fora, é a identidade da célula.",
        figuraDescricao = "Esquema da membrana plasmática com bicamada de fosfolipídios, proteína integral atravessando a membrana, proteína periférica na face interna, colesterol entre as caudas e glicocálix na face externa.",
        mnemonico = "Ocludente veda, desmossomo segura, gap conversa. E na membrana: cabeça ama água, cauda foge dela.",
        feynman = listOf(
            "A membrana é uma parede de gordura com portas de proteína: o que é gorduroso atravessa, o que é polar precisa de porta.",
            "As peças se movem de lado dentro da parede, por isso o modelo se chama mosaico fluido.",
            "Colesterol e temperatura mudam o quanto essa parede está firme ou mole, e isso muda o transporte."
        ),
        mapa = listOf("Bicamada fosfolipídica", "Proteínas: canais, transportadores, receptores", "Transporte passivo × ativo", "Junções ligam células e tecidos", "Pegadinha: osmose é água, não soluto")
    )
    "s1-lei-11892" -> FerramentasTema(
        figuraTitulo = "Infográfico: percentuais do art. 8º e estrutura multicampi",
        figuraLegenda = "O que olhar: 50% e 20% são pisos de garantia, não fatias que somam 100%. Abaixo, a estrutura: um Instituto Federal, uma Reitoria e vários campi.",
        figuraDescricao = "Barra proporcional com cinquenta por cento para o ensino técnico de nível médio, vinte por cento para licenciatura e o restante para as demais ofertas, seguida de organograma simples com Instituto Federal ligado a Reitoria e campi.",
        mnemonico = "Art. 6º é missão, art. 7º é ministrar. E o 8º guarda dois pisos: 50 técnico, 20 licenciatura.",
        feynman = listOf(
            "O Instituto Federal é uma escola pública que junta ensino médio técnico, graduação e pós no mesmo lugar, com pesquisa e extensão.",
            "A lei manda ele guardar pelo menos metade das vagas para o técnico de nível médio e um quinto para formar professores.",
            "Ele funciona com uma Reitoria que coordena vários campi, cada um enraizado na sua região."
        ),
        mapa = listOf("Rede Federal de EPT (Lei 11.892/2008)", "Finalidades art. 6º: missão", "Objetivos art. 7º: oferta de cursos", "Art. 8º: pisos de 50% e 20%", "Pegadinha: trocar finalidade por objetivo")
    )
    "s1-bioquimica-enzimas" -> FerramentasTema(
        figuraTitulo = "Figura: curvas de Michaelis-Menten (esquema)",
        figuraLegenda = "O que olhar: a curva verde satura na Vmax. A dourada (competitiva) chega à mesma Vmax, só precisa de mais substrato. A petróleo (não competitiva) satura mais baixo: a Vmax caiu. Valores esquemáticos, sem escala numérica.",
        figuraDescricao = "Gráfico esquemático da velocidade da reação contra a concentração de substrato, com três curvas: sem inibidor, com inibidor competitivo alcançando a mesma velocidade máxima e com inibidor não competitivo saturando abaixo dela, com marcações de Km e Vmax.",
        mnemonico = "Competitiva compete pelo sítio: Km sobe, Vmax fica. Não competitiva: Vmax cai, Km nem aí.",
        feynman = listOf(
            "A enzima é uma máquina com uma boca, o sítio ativo, onde o substrato encaixa para virar produto.",
            "Com pouco substrato, a máquina espera; com muito, todas as bocas estão ocupadas e a velocidade trava no máximo, a Vmax.",
            "Inibidor competitivo senta na boca e atrapalha a entrada; não competitivo quebra a máquina por outro lado, e aí nem substrato de sobra resolve."
        ),
        mapa = listOf("Sítio ativo e especificidade", "Saturação: Vmax e Km (afinidade)", "Inibição competitiva × não competitiva", "Temperatura e pH: ótimo e desnaturação", "Pegadinha: enzima não muda o equilíbrio")
    )
    else -> null
}

@Composable
fun TituloSecaoIcone(texto: String, icone: ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = Espaco.sm, bottom = Espaco.xs)) {
        Icon(icone, null, Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(Espaco.sm))
        Text(texto, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun TabelaComparativa(tabela: TabelaEstudo) {
    val larguras = when (tabela.cabecalho.size) {
        2 -> listOf(148.dp, 248.dp)
        3 -> listOf(132.dp, 168.dp, 168.dp)
        4 -> listOf(124.dp, 104.dp, 140.dp, 148.dp)
        else -> listOf(116.dp, 132.dp, 72.dp, 72.dp, 132.dp)
    }
    Column {
        Text(tabela.titulo, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(Espaco.sm))
        Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant,
                MaterialTheme.shapes.large)) {
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                Row(Modifier.background(MaterialTheme.colorScheme.primaryContainer)) {
                    tabela.cabecalho.forEachIndexed { i, titulo ->
                        Text(titulo, style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.width(larguras.getOrElse(i) { 132.dp })
                                .padding(horizontal = Espaco.md, vertical = Espaco.md))
                    }
                }
                tabela.linhas.forEachIndexed { indice, linha ->
                    Row(Modifier.background(
                        if (indice % 2 == 0) MaterialTheme.colorScheme.surfaceContainerLow
                        else MaterialTheme.colorScheme.surfaceContainer)) {
                        linha.forEachIndexed { i, celula ->
                            Text(celula, style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.width(larguras.getOrElse(i) { 132.dp })
                                    .padding(horizontal = Espaco.md, vertical = Espaco.md))
                        }
                    }
                }
            }
        }
        if (tabela.nota.isNotBlank()) {
            Spacer(Modifier.height(Espaco.sm))
            Text(tabela.nota, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun MapaDoTema(nos: List<String>) {
    Cartao(Modifier.fillMaxWidth()) {
        nos.forEachIndexed { i, no ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(28.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center) {
                    Text("${i + 1}", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Spacer(Modifier.width(Espaco.md))
                Text(no, style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (i == 0 || i == nos.lastIndex)
                        FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.weight(1f))
            }
            if (i < nos.lastIndex) {
                Row {
                    Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.ArrowDownward, null, Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(Espaco.xs))
                }
                Spacer(Modifier.height(Espaco.xs))
            }
        }
    }
}

@Composable
fun BlocoFerramenta(icone: ImageVector, titulo: String, linhas: List<String>) {
    Cartao(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconeCirculo(icone, MaterialTheme.colorScheme.tertiaryContainer,
                MaterialTheme.colorScheme.onTertiaryContainer)
            Spacer(Modifier.width(Espaco.lg))
            Text(titulo, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(Espaco.md))
        linhas.forEach { linha ->
            Text(linha, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(Espaco.sm))
        }
    }
}

private fun DrawScope.rotulo(texto: String, x: Float, y: Float, tamanho: Float,
                             cor: Color, bold: Boolean = false,
                             align: Paint.Align = Paint.Align.CENTER) {
    val paint = Paint().apply {
        textSize = tamanho * density
        color = cor.toArgb()
        textAlign = align
        isFakeBoldText = bold
        isAntiAlias = true
    }
    drawContext.canvas.nativeCanvas.drawText(texto, x, y + paint.textSize * 0.35f, paint)
}

private fun DrawScope.linhaGuia(de: Offset, para: Offset, cor: Color) {
    drawLine(cor, de, para, strokeWidth = 1.2f * density, cap = StrokeCap.Round)
}

private fun genotipoPunnett(g1: String, g2: String): String {
    fun locus(a: Char, b: Char): String =
        if (a.isUpperCase() || b.isLowerCase()) "$a$b" else "$b$a"
    return locus(g1[0], g2[0]) + locus(g1[1], g2[1])
}

private fun corFenotipo(genotipo: String): Color {
    val temA = genotipo[0] == 'A' || genotipo[1] == 'A'
    val temB = genotipo[2] == 'B' || genotipo[3] == 'B'
    return when {
        temA && temB -> Verde.copy(alpha = 0.30f)
        temA -> Dourado.copy(alpha = 0.50f)
        temB -> Petroleo.copy(alpha = 0.32f)
        else -> Color(0xFF8A8D93).copy(alpha = 0.38f)
    }
}

private fun DrawScope.desenharPunnett(texto: Color, suave: Color) {
    val gametas = listOf("AB", "Ab", "aB", "ab")
    val gx = size.width * 0.13f
    val gy = size.height * 0.13f
    val celulaL = (size.width - gx) / 4f
    val celulaA = (size.height - gy) / 4f
    gametas.forEachIndexed { j, g ->
        rotulo(g, gx + celulaL * (j + 0.5f), gy * 0.52f, 14f, texto, bold = true)
    }
    gametas.forEachIndexed { i, gLinha ->
        rotulo(gLinha, gx * 0.5f, gy + celulaA * (i + 0.5f), 14f, texto, bold = true)
        gametas.forEachIndexed { j, gColuna ->
            val genotipo = genotipoPunnett(gLinha, gColuna)
            val x = gx + celulaL * j
            val y = gy + celulaA * i
            drawRect(corFenotipo(genotipo), Offset(x, y), Size(celulaL, celulaA))
            drawRect(suave, Offset(x, y), Size(celulaL, celulaA),
                style = Stroke(width = 1f * density))
            rotulo(genotipo, x + celulaL / 2f, y + celulaA / 2f, 13f, texto,
                bold = genotipo == "aabb")
        }
    }
}

private fun DrawScope.desenharMembrana(texto: Color, suave: Color) {
    val w = size.width; val h = size.height
    val meio = h * 0.52f
    val banda = h * 0.30f
    val topo = meio - banda / 2f
    val base = meio + banda / 2f
    val raio = w * 0.017f
    var x = raio * 1.4f
    while (x < w - raio) {
        drawCircle(VerdeVivo.copy(alpha = 0.85f), raio, Offset(x, topo))
        drawCircle(VerdeVivo.copy(alpha = 0.85f), raio, Offset(x, base))
        linhaGuia(Offset(x - raio * 0.5f, topo + raio), Offset(x - raio * 0.8f, meio - 2f * density),
            suave.copy(alpha = 0.75f))
        linhaGuia(Offset(x + raio * 0.5f, topo + raio), Offset(x + raio * 0.8f, meio - 2f * density),
            suave.copy(alpha = 0.75f))
        linhaGuia(Offset(x - raio * 0.5f, base - raio), Offset(x - raio * 0.8f, meio + 2f * density),
            suave.copy(alpha = 0.75f))
        linhaGuia(Offset(x + raio * 0.5f, base - raio), Offset(x + raio * 0.8f, meio + 2f * density),
            suave.copy(alpha = 0.75f))
        x += raio * 2.9f
    }
    // Colesterol entre as caudas
    listOf(0.44f, 0.52f, 0.84f).forEach { fx ->
        drawCircle(Dourado, raio * 0.95f, Offset(w * fx, meio - banda * 0.18f))
        drawCircle(Dourado, raio * 0.95f, Offset(w * fx + raio, meio + banda * 0.18f))
    }
    // Proteína periférica na face interna
    drawOval(Dourado.copy(alpha = 0.9f),
        Offset(w * 0.24f, base + raio * 0.4f), Size(w * 0.13f, h * 0.09f))
    // Glicoproteína com glicocálix na face externa
    val gx = w * 0.185f
    drawRoundRect(Petroleo, Offset(gx - w * 0.028f, topo - h * 0.05f),
        Size(w * 0.056f, banda + h * 0.10f), CornerRadius(10f * density, 10f * density))
    linhaGuia(Offset(gx, topo - h * 0.05f), Offset(gx, h * 0.20f), VerdeVivo)
    linhaGuia(Offset(gx, h * 0.20f), Offset(gx - w * 0.045f, h * 0.13f), VerdeVivo)
    linhaGuia(Offset(gx, h * 0.20f), Offset(gx + w * 0.045f, h * 0.13f), VerdeVivo)
    listOf(gx - w * 0.045f, gx, gx + w * 0.045f).forEach { cx ->
        drawCircle(Dourado, raio * 1.15f, Offset(cx, h * 0.115f))
    }
    // Proteína integral com canal
    val px = w * 0.63f
    drawRoundRect(Petroleo, Offset(px, topo - h * 0.07f),
        Size(w * 0.10f, banda + h * 0.14f), CornerRadius(12f * density, 12f * density))
    linhaGuia(Offset(px + w * 0.05f, topo - h * 0.07f), Offset(px + w * 0.05f, base + h * 0.07f),
        Color.White.copy(alpha = 0.9f))
    // Rótulos
    rotulo("glicocálix", gx, h * 0.045f, 12f, texto, bold = true)
    rotulo("meio extracelular", w - 4f * density, h * 0.045f, 11.5f, suave,
        align = Paint.Align.RIGHT)
    rotulo("bicamada", 4f * density, meio, 11.5f, texto, bold = true, align = Paint.Align.LEFT)
    rotulo("proteína integral", px + w * 0.115f, meio - h * 0.04f, 11.5f, texto,
        bold = true, align = Paint.Align.LEFT)
    linhaGuia(Offset(px + w * 0.10f, meio - h * 0.04f), Offset(px + w * 0.112f, meio - h * 0.04f), suave)
    rotulo("proteína periférica", w * 0.305f, h * 0.94f, 11.5f, texto, bold = true)
    linhaGuia(Offset(w * 0.305f, base + h * 0.10f), Offset(w * 0.305f, h * 0.895f), suave)
    rotulo("colesterol", w * 0.52f, h * 0.94f, 11.5f, texto, bold = true)
    linhaGuia(Offset(w * 0.52f, meio + banda * 0.22f), Offset(w * 0.52f, h * 0.895f), suave)
    rotulo("citoplasma", w - 4f * density, h * 0.94f, 11.5f, suave, align = Paint.Align.RIGHT)
}

private fun DrawScope.caixaInfografico(textoCaixa: String, centroX: Float, centroY: Float,
                                       largura: Float, altura: Float, fundo: Color,
                                       borda: Color, texto: Color, tamanho: Float = 13f) {
    val canto = CornerRadius(12f * density, 12f * density)
    drawRoundRect(fundo, Offset(centroX - largura / 2f, centroY - altura / 2f),
        Size(largura, altura), canto)
    drawRoundRect(borda, Offset(centroX - largura / 2f, centroY - altura / 2f),
        Size(largura, altura), canto, style = Stroke(width = 1.4f * density))
    rotulo(textoCaixa, centroX, centroY, tamanho, texto, bold = true)
}

private fun DrawScope.desenharLei(texto: Color, suave: Color) {
    val w = size.width; val h = size.height
    val barraY = h * 0.06f
    val barraA = h * 0.17f
    val seg50 = w * 0.50f; val seg20 = w * 0.20f
    drawRoundRect(Verde, Offset(0f, barraY), Size(seg50, barraA),
        CornerRadius(10f * density, 10f * density))
    drawRect(Dourado, Offset(seg50, barraY), Size(seg20, barraA))
    drawRoundRect(suave.copy(alpha = 0.35f), Offset(seg50 + seg20, barraY),
        Size(w - seg50 - seg20, barraA), CornerRadius(10f * density, 10f * density))
    rotulo("≥50%", seg50 / 2f, barraY + barraA / 2f, 16f, Color.White, bold = true)
    rotulo("≥20%", seg50 + seg20 / 2f, barraY + barraA / 2f, 14f, Color(0xFF3A2C05), bold = true)
    rotulo("demais", seg50 + seg20 + (w - seg50 - seg20) / 2f, barraY + barraA / 2f, 12f, texto)
    rotulo("técnico nível médio", seg50 / 2f, barraY + barraA + h * 0.055f, 11.5f, texto)
    rotulo("licenciatura", seg50 + seg20 / 2f, barraY + barraA + h * 0.055f, 11.5f, texto)
    rotulo("sem % fixo", seg50 + seg20 + (w - seg50 - seg20) / 2f,
        barraY + barraA + h * 0.055f, 11.5f, texto)
    // Organograma multicampi
    val ifY = h * 0.56f
    caixaInfografico("Instituto Federal", w / 2f, ifY, w * 0.46f, h * 0.15f,
        Petroleo.copy(alpha = 0.18f), Petroleo, texto, 14f)
    val baixoY = h * 0.86f
    linhaGuia(Offset(w / 2f, ifY + h * 0.075f), Offset(w / 2f, h * 0.71f), suave)
    linhaGuia(Offset(w * 0.27f, h * 0.71f), Offset(w * 0.73f, h * 0.71f), suave)
    linhaGuia(Offset(w * 0.27f, h * 0.71f), Offset(w * 0.27f, baixoY - h * 0.075f), suave)
    linhaGuia(Offset(w * 0.73f, h * 0.71f), Offset(w * 0.73f, baixoY - h * 0.075f), suave)
    caixaInfografico("Reitoria", w * 0.27f, baixoY, w * 0.36f, h * 0.15f,
        Verde.copy(alpha = 0.16f), Verde, texto)
    caixaInfografico("Campi", w * 0.73f, baixoY, w * 0.36f, h * 0.15f,
        Dourado.copy(alpha = 0.25f), Dourado, texto)
}

private fun DrawScope.desenharEnzimas(texto: Color, suave: Color) {
    val w = size.width; val h = size.height
    val x0 = w * 0.15f; val x1 = w * 0.97f
    val y0 = h * 0.12f; val y1 = h * 0.84f
    fun px(s: Float) = x0 + (s / 10f) * (x1 - x0)
    fun py(v: Float) = y1 - (v / 1.15f) * (y1 - y0)
    // Eixos
    linhaGuia(Offset(x0, y1), Offset(x1, y1), suave)
    linhaGuia(Offset(x0, y1), Offset(x0, y0 - h * 0.04f), suave)
    rotulo("v", x0 - w * 0.055f, y0 - h * 0.02f, 14f, texto, bold = true)
    rotulo("[S]", x1 - w * 0.02f, y1 + h * 0.07f, 13f, texto, bold = true)
    // Vmax tracejada
    drawLine(suave, Offset(x0, py(1f)), Offset(x1, py(1f)),
        strokeWidth = 1.2f * density,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f * density, 6f * density)))
    rotulo("Vmax", x0 - w * 0.055f, py(1f), 11.5f, texto, bold = true)
    fun curva(vmax: Float, km: Float, cor: Color) {
        val caminho = Path()
        var s = 0f
        while (s <= 10.01f) {
            val v = vmax * s / (km + s)
            if (s == 0f) caminho.moveTo(px(s), py(v)) else caminho.lineTo(px(s), py(v))
            s += 0.1f
        }
        drawPath(caminho, cor, style = Stroke(width = 3f * density, cap = StrokeCap.Round))
    }
    curva(0.55f, 1f, Petroleo)
    curva(1f, 3f, Color(0xFFB8860B))
    curva(1f, 1f, VerdeVivo)
    // Marcadores de Km (sem inibidor e competitiva, v = Vmax/2)
    listOf(1f to VerdeVivo, 3f to Color(0xFFB8860B)).forEach { (km, cor) ->
        drawCircle(cor, 4.5f * density, Offset(px(km), py(0.5f)))
        drawLine(cor.copy(alpha = 0.7f), Offset(px(km), py(0.5f)), Offset(px(km), y1),
            strokeWidth = 1.2f * density,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * density, 5f * density)))
    }
    rotulo("Km", px(1f), y1 + h * 0.07f, 11.5f, VerdeVivo, bold = true)
    rotulo("Km aparente ↑", px(3f) + w * 0.02f, y1 + h * 0.07f, 11.5f,
        Color(0xFFB8860B), bold = true, align = Paint.Align.LEFT)
    rotulo("sem inibidor", x1, py(0.91f) - h * 0.045f, 11.5f, VerdeVivo,
        bold = true, align = Paint.Align.RIGHT)
    rotulo("competitiva", x1, py(0.77f) + h * 0.055f, 11.5f, Color(0xFFB8860B),
        bold = true, align = Paint.Align.RIGHT)
    rotulo("não competitiva", x1, py(0.50f) - h * 0.045f, 11.5f, Petroleo,
        bold = true, align = Paint.Align.RIGHT)
}

@Composable
private fun LegendaFigura(cor: Color, textoLegenda: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(cor))
        Spacer(Modifier.width(Espaco.sm))
        Text(textoLegenda, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f))
    }
}

@Composable
fun FiguraDoTema(tema: TemaEstudo, ferramentas: FerramentasTema) {
    val corTexto = MaterialTheme.colorScheme.onSurface
    val corSuave = MaterialTheme.colorScheme.onSurfaceVariant
    Cartao(Modifier.fillMaxWidth()) {
        Text(ferramentas.figuraTitulo, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(Espaco.md))
        Canvas(Modifier.fillMaxWidth()
            .height(if (tema.id == "s1-genetica-mendel") 320.dp else 288.dp)
            .semantics { contentDescription = ferramentas.figuraDescricao }) {
            when (tema.id) {
                "s1-genetica-mendel" -> desenharPunnett(corTexto, corSuave)
                "s1-biologia-celular" -> desenharMembrana(corTexto, corSuave)
                "s1-lei-11892" -> desenharLei(corTexto, corSuave)
                "s1-bioquimica-enzimas" -> desenharEnzimas(corTexto, corSuave)
            }
        }
        when (tema.id) {
            "s1-genetica-mendel" -> {
                Spacer(Modifier.height(Espaco.md))
                Column(verticalArrangement = Arrangement.spacedBy(Espaco.sm)) {
                    LegendaFigura(Verde.copy(alpha = 0.55f), "9 — A_B_ (dois dominantes)")
                    LegendaFigura(Dourado.copy(alpha = 0.75f), "3 — A_bb (só A dominante)")
                    LegendaFigura(Petroleo.copy(alpha = 0.55f), "3 — aaB_ (só B dominante)")
                    LegendaFigura(Color(0xFF8A8D93).copy(alpha = 0.6f), "1 — aabb (dois recessivos)")
                }
            }
            "s1-bioquimica-enzimas" -> {
                Spacer(Modifier.height(Espaco.md))
                Column(verticalArrangement = Arrangement.spacedBy(Espaco.sm)) {
                    LegendaFigura(VerdeVivo, "Sem inibidor: Km marca a afinidade")
                    LegendaFigura(Color(0xFFB8860B), "Competitiva: mesma Vmax, Km aparente maior")
                    LegendaFigura(Petroleo, "Não competitiva: Vmax menor, Km igual")
                }
            }
        }
        Spacer(Modifier.height(Espaco.md))
        Text(ferramentas.figuraLegenda, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(Espaco.sm))
        Text("Descrição da figura: ${ferramentas.figuraDescricao}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun TelaFicha(tema: TemaEstudo, prefs: Prefs, margem: Dp,
              voltar: () -> Unit, abrirFila: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var mensagem by remember { mutableStateOf<String?>(null) }
    val hoje = LocalDate.now()
    val teoriaDeHoje = !hoje.isBefore(INICIO) &&
        tarefasDoDia(hoje).any { it.tipo == TipoTarefa.TEORIA && it.titulo == tema.titulo }
    var teoriaFeita by remember {
        mutableStateOf(prefs.getBool("check-$hoje-${tema.titulo}"))
    }
    val ferramentas = ferramentasDoTema(tema.id)
    val tabelas = tabelasDoTema(tema.id)
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = margem, vertical = Espaco.lg),
        verticalArrangement = Arrangement.spacedBy(Espaco.md)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = voltar, modifier = Modifier.size(Espaco.toqueMin)) {
                    Icon(Icons.Filled.ArrowBack, "Voltar para a lista de temas")
                }
                Text("Ficha do tema", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(Espaco.sm))
            Box(Modifier.clip(CircleShape)
                .background(MaterialTheme.colorScheme.tertiaryContainer)
                .padding(horizontal = Espaco.md, vertical = Espaco.sm)) {
                Text("Semana ${tema.semana} · ${tema.disciplina}" +
                    if (tema.bloco.isNotBlank()) " · ${tema.bloco}" else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer)
            }
            Spacer(Modifier.height(Espaco.md))
            Text(tema.titulo, style = MaterialTheme.typography.headlineSmall)
            if (tema.referencia.isNotBlank()) {
                Spacer(Modifier.height(Espaco.sm))
                Text(tema.referencia, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (tema.banca.isNotEmpty()) {
            item { TituloSecaoIcone("O que a banca cobra", Icons.Filled.Assignment) }
            items(tema.banca) { item ->
                Row(Modifier.fillMaxWidth().padding(vertical = Espaco.xs)) {
                    Icon(Icons.Filled.CheckCircle, null, Modifier.size(20.dp), tint = VerdeVivo)
                    Spacer(Modifier.width(Espaco.md))
                    Text(item, style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f))
                }
            }
        }
        if (ferramentas != null) {
            item { TituloSecaoIcone("Figura para enxergar o tema", Icons.Filled.Insights) }
            item { FiguraDoTema(tema, ferramentas) }
        }
        if (tema.conceitos.isNotEmpty()) {
            item { TituloSecaoIcone("Conceitos-chave", Icons.Filled.Lightbulb) }
            items(tema.conceitos) { c ->
                Cartao(Modifier.fillMaxWidth()) {
                    if (c.titulo.isNotBlank())
                        Text(c.titulo, style = MaterialTheme.typography.titleSmall)
                    if (c.texto.isNotBlank()) {
                        Spacer(Modifier.height(Espaco.sm))
                        Text(c.texto, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
        if (tabelas.isNotEmpty()) {
            item { TituloSecaoIcone("Tabelas comparativas", Icons.Filled.TableChart) }
            items(tabelas) { tabela -> TabelaComparativa(tabela) }
        }
        if (ferramentas != null) {
            item { TituloSecaoIcone("Mapa do tema", Icons.Filled.AccountTree) }
            item { MapaDoTema(ferramentas.mapa) }
            item { TituloSecaoIcone("Explique como se fosse para um aluno", Icons.Filled.Psychology) }
            item {
                BlocoFerramenta(Icons.Filled.School, "Método Feynman em 3 frases",
                    ferramentas.feynman)
            }
            item { TituloSecaoIcone("Frase-âncora", Icons.Filled.Bookmark) }
            item {
                BlocoFerramenta(Icons.Filled.Bookmark, "Para lembrar na hora da prova",
                    listOf(ferramentas.mnemonico))
            }
        }
        if (tema.pegadinhas.isNotEmpty()) {
            item { TituloSecaoIcone("Pegadinhas de prova", Icons.Filled.Warning) }
            item {
                Card(shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                    Column(Modifier.padding(Espaco.lg),
                        verticalArrangement = Arrangement.spacedBy(Espaco.md)) {
                        tema.pegadinhas.forEach { p ->
                            Row {
                                Icon(Icons.Filled.Warning, null, Modifier.size(20.dp),
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer)
                                Spacer(Modifier.width(Espaco.md))
                                Text(p, style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
        if (tema.resumo.isNotBlank()) {
            item { TituloSecaoIcone("Resumo de 1 página", Icons.Filled.MenuBook) }
            item {
                Cartao(Modifier.fillMaxWidth()) {
                    Text(tema.resumo, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        item { TituloSecaoIcone("Flashcards do tema", Icons.Filled.Style) }
        item {
            Cartao(Modifier.fillMaxWidth(), onClick = abrirFila) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconeCirculo(Icons.Filled.Style, MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.onPrimaryContainer)
                    Spacer(Modifier.width(Espaco.lg))
                    Column(Modifier.weight(1f)) {
                        Text("${tema.flashcards.size} cartas deste tema",
                            style = MaterialTheme.typography.titleSmall)
                        Text("Na fila do dia, com repetição D+1, D+7 e D+30.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Filled.ArrowForward, "Abrir flashcards",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (tema.videos.isNotEmpty()) {
            item { TituloSecaoIcone("Videoaulas curadas", Icons.Filled.PlayArrow) }
            items(tema.videos) { v ->
                Cartao(Modifier.fillMaxWidth(), onClick = {
                    mensagem = abrirVideo(ctx, v)
                }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconeCirculo(Icons.Filled.PlayArrow,
                            MaterialTheme.colorScheme.errorContainer,
                            MaterialTheme.colorScheme.onErrorContainer)
                        Spacer(Modifier.width(Espaco.lg))
                        Column(Modifier.weight(1f)) {
                            Text(v.titulo, style = MaterialTheme.typography.titleSmall,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(if (v.canal.isNotBlank()) "${v.canal} · YouTube" else "YouTube",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Filled.OpenInNew, "Abrir videoaula",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(Espaco.sm))
            OutlinedButton(onClick = { mensagem = compartilharPdfFicha(ctx, tema) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = CircleShape) {
                Icon(Icons.Filled.PictureAsPdf, null, Modifier.size(20.dp))
                Spacer(Modifier.width(Espaco.sm))
                Text("Ficha em PDF · gerar e compartilhar",
                    style = MaterialTheme.typography.titleSmall)
            }
            mensagem?.let { msg ->
                Spacer(Modifier.height(Espaco.md))
                Text(msg, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (teoriaDeHoje) {
                Spacer(Modifier.height(Espaco.md))
                BotaoPrimario(
                    if (teoriaFeita) "Teoria de hoje concluída" else "Concluir teoria de hoje",
                    if (teoriaFeita) Icons.Filled.CheckCircle else Icons.Filled.Check,
                    {
                        teoriaFeita = true
                        prefs.setBool("check-$hoje-${tema.titulo}", true)
                    }, Modifier.fillMaxWidth(), enabled = !teoriaFeita)
            }
            Spacer(Modifier.height(Espaco.lg))
        }
    }
}

private fun abrirVideo(ctx: Context, video: VideoAula): String? {
    return try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(video.url)))
        null
    } catch (e: Exception) {
        "Não consegui abrir o vídeo. Confira a conexão e tente de novo."
    }
}

@Composable
fun TelaFlashcards(estudo: List<TemaEstudo>, banco: List<Questao>, prefs: Prefs,
                   margem: Dp, voltar: () -> Unit) {
    var fila by remember { mutableStateOf(filaDoDia(montarCartas(estudo, banco, prefs), prefs)) }
    var idx by remember { mutableStateOf(0) }
    var virada by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(horizontal = margem, vertical = Espaco.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = voltar, modifier = Modifier.size(Espaco.toqueMin)) {
                Icon(Icons.Filled.ArrowBack, "Voltar")
            }
            Column(Modifier.weight(1f)) {
                Text("Flashcards de hoje", style = MaterialTheme.typography.titleLarge)
                Text(if (fila.isEmpty()) "Fila vazia"
                     else "Carta ${minOf(idx + 1, fila.size)} de ${fila.size} · D+1, D+7 e D+30",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(Espaco.lg))
        if (fila.isEmpty() || idx >= fila.size) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                IconeCirculo(Icons.Filled.CheckCircle, MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.onPrimaryContainer, 64)
                Spacer(Modifier.height(Espaco.xl))
                Text(if (fila.isEmpty()) "Nenhuma carta vencendo hoje"
                     else "Fila de hoje concluída",
                    style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Spacer(Modifier.height(Espaco.sm))
                Text("Cartas novas entram com o tema da semana; erros e chutes " +
                    "do simulado viram carta automaticamente.",
                    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(Espaco.xl))
                BotaoPrimario("Voltar", Icons.Filled.ArrowBack, voltar, Modifier.fillMaxWidth())
            }
        } else {
        val carta = fila[idx]
        BarraPercentual(idx.toFloat() / fila.size)
        Spacer(Modifier.height(Espaco.lg))
        val forma = MaterialTheme.shapes.extraLarge
        Box(Modifier.fillMaxWidth().weight(1f).clip(forma)
            .background(if (virada) MaterialTheme.colorScheme.surfaceContainer
                        else Color.Transparent)
            .then(if (virada) Modifier
                  else Modifier.background(Brush.linearGradient(
                      listOf(Color(0xFF0F4C5C), Color(0xFF14532D)))))
            .clickable { virada = !virada }
            .padding(Espaco.xl)) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Text("${carta.origem} · ${if (virada) "verso" else "frente"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (virada) MaterialTheme.colorScheme.onSurfaceVariant
                            else Color.White.copy(alpha = 0.82f))
                Spacer(Modifier.height(Espaco.md))
                Text(if (virada) carta.verso else carta.frente,
                    style = MaterialTheme.typography.titleLarge,
                    color = if (virada) MaterialTheme.colorScheme.onSurface else Color.White)
                Spacer(Modifier.height(Espaco.lg))
                Text(if (virada) "Toque para voltar à frente" else "Toque para revelar a resposta",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (virada) MaterialTheme.colorScheme.onSurfaceVariant
                            else Color.White.copy(alpha = 0.82f))
            }
        }
        Spacer(Modifier.height(Espaco.lg))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Espaco.md)) {
            OutlinedButton(onClick = {
                responderCarta(prefs, carta, sei = false); idx++; virada = false
            }, modifier = Modifier.weight(1f).heightIn(min = 56.dp), shape = CircleShape,
                enabled = virada) {
                Icon(Icons.Filled.Close, null, Modifier.size(20.dp))
                Spacer(Modifier.width(Espaco.sm))
                Text("Errei · amanhã", style = MaterialTheme.typography.titleSmall)
            }
            BotaoPrimario("Sei · avançar", Icons.Filled.Check, {
                responderCarta(prefs, carta, sei = true); idx++; virada = false
            }, Modifier.weight(1f), enabled = virada)
        }
        if (!virada) {
            Spacer(Modifier.height(Espaco.sm))
            Text("Revele a resposta antes de marcar: é a recuperação ativa que fixa.",
                style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(Espaco.lg))
        }
    }
}

// ---------- PDF da ficha (mesmo conteúdo/estrutura, padrão dos editais) ----------
private fun compartilharPdfFicha(ctx: Context, tema: TemaEstudo): String? {
    return try {
        val arquivo = gerarPdfFicha(ctx, tema)
            ?: return "Não consegui gerar o PDF agora. Tente de novo."
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", arquivo)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Ficha EBTT — ${tema.titulo}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(intent, "Compartilhar ficha em PDF"))
        null
    } catch (e: Exception) {
        "Não consegui compartilhar o PDF. Tente de novo."
    }
}

private fun gerarPdfFicha(ctx: Context, tema: TemaEstudo): File? {
    // Documento A4 de estudo: cabeçalho com tema/semana/bloco/padrão,
    // seções na mesma ordem da ficha nativa (figura, tabelas e ferramentas
    // incluídas, desenhadas no canvas do PDF) e rodapé com página.
    val largura = 595; val altura = 842; val margem = 48f
    val larguraTexto = largura - 2 * margem
    val doc = PdfDocument()
    try {
        val pTitulo = Paint().apply { textSize = 20f; isFakeBoldText = true; color = 0xFF14532D.toInt(); isAntiAlias = true }
        val pSub = Paint().apply { textSize = 11f; color = 0xFF5F5F5A.toInt(); isAntiAlias = true }
        val pSecao = Paint().apply { textSize = 13f; isFakeBoldText = true; color = 0xFF14532D.toInt(); isAntiAlias = true }
        val pConceito = Paint().apply { textSize = 11.5f; isFakeBoldText = true; color = 0xFF1C1C1A.toInt(); isAntiAlias = true }
        val pCorpo = Paint().apply { textSize = 11f; color = 0xFF1C1C1A.toInt(); isAntiAlias = true }
        val pRodape = Paint().apply { textSize = 9f; color = 0xFF5F5F5A.toInt(); isAntiAlias = true }
        val ferramentas = ferramentasDoTema(tema.id)
        val tabelas = tabelasDoTema(tema.id)

        var pagina = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(largura, altura, pagina).create())
        var canvas = page.canvas
        val limiteY = altura - margem - 8f
        var y = margem + 16f
        fun cabecalhoRodape() {
            canvas.drawText("EBTT Estudos · Semana ${tema.semana} · ${tema.disciplina}" +
                if (tema.bloco.isNotBlank()) " · ${tema.bloco}" else "",
                margem, 32f, pRodape)
            canvas.drawText("Página $pagina · Padrão: editais EBTT de IF (AOCP, banca mais frequente)",
                margem, altura - 28f, pRodape)
        }
        fun novaPagina() {
            doc.finishPage(page); pagina++
            page = doc.startPage(PdfDocument.PageInfo.Builder(largura, altura, pagina).create())
            canvas = page.canvas; cabecalhoRodape(); y = margem + 16f
        }
        fun garantir(alturaNecessaria: Float) {
            if (y + alturaNecessaria > limiteY) novaPagina()
        }
        fun quebrar(texto: String, paint: Paint, larguraDisp: Float = larguraTexto): List<String> {
            val out = mutableListOf<String>()
            texto.split("\n").forEach { paragrafo ->
                var resto = paragrafo.trim()
                if (resto.isEmpty()) { out.add(""); return@forEach }
                while (resto.isNotEmpty()) {
                    val n = paint.breakText(resto, true, larguraDisp, null)
                    if (n <= 0) break
                    var corte = n
                    if (n < resto.length) {
                        val espaco = resto.lastIndexOf(' ', n)
                        if (espaco > n / 2) corte = espaco
                    }
                    out.add(resto.substring(0, corte).trim())
                    resto = resto.substring(corte).trim()
                }
            }
            return out
        }
        fun texto(texto: String, paint: Paint, alturaLinha: Float, espacoAntes: Float = 0f) {
            quebrar(texto, paint).forEachIndexed { i, linha ->
                val antes = if (i == 0) espacoAntes else 0f
                garantir(antes + alturaLinha)
                y += antes
                if (linha.isNotBlank()) canvas.drawText(linha, margem, y, paint)
                y += alturaLinha
            }
        }
        fun secao(titulo: String) {
            garantir(44f)
            texto(titulo, pSecao, 17f, 16f)
        }
        fun tabelaPdf(tabela: TabelaEstudo) {
            texto(tabela.titulo, pConceito, 16f, 12f)
            val pesos = when (tabela.cabecalho.size) {
                2 -> listOf(1f, 1.7f)
                3 -> listOf(1f, 1.25f, 1.25f)
                4 -> listOf(0.95f, 0.8f, 1.05f, 1.1f)
                else -> listOf(0.9f, 1.05f, 0.55f, 0.55f, 1f)
            }
            val soma = pesos.sum()
            val larguras = pesos.map { larguraTexto * it / soma }
            val pCab = Paint().apply { textSize = 10f; isFakeBoldText = true; color = 0xFFFFFFFF.toInt(); isAntiAlias = true }
            val pCel = Paint().apply { textSize = 10f; color = 0xFF1C1C1A.toInt(); isAntiAlias = true }
            val pCelBold = Paint().apply { textSize = 10f; isFakeBoldText = true; color = 0xFF1C1C1A.toInt(); isAntiAlias = true }
            val pFundoCab = Paint().apply { color = 0xFF14532D.toInt() }
            val pFundoAlt = Paint().apply { color = 0xFFF3EFE3.toInt() }
            val pBorda = Paint().apply { color = 0xFFD8D2C0.toInt(); style = Paint.Style.STROKE; strokeWidth = 0.7f }
            fun desenharLinha(celulas: List<String>, cabecalho: Boolean, alternada: Boolean) {
                val linhasCelulas = celulas.mapIndexed { i, celula ->
                    quebrar(celula, if (cabecalho) pCab else pCel, larguras[i] - 12f)
                }
                val alturaLinha = (linhasCelulas.maxOfOrNull { it.size } ?: 1) * 13.5f + 10f
                if (y + alturaLinha > limiteY) {
                    novaPagina()
                    if (!cabecalho) desenharLinha(tabela.cabecalho, cabecalho = true, alternada = false)
                }
                var x = margem
                celulas.forEachIndexed { i, _ ->
                    if (cabecalho) canvas.drawRect(x, y, x + larguras[i], y + alturaLinha, pFundoCab)
                    else if (alternada) canvas.drawRect(x, y, x + larguras[i], y + alturaLinha, pFundoAlt)
                    canvas.drawRect(x, y, x + larguras[i], y + alturaLinha, pBorda)
                    val paintCelula = when {
                        cabecalho -> pCab
                        i == 0 -> pCelBold
                        else -> pCel
                    }
                    linhasCelulas[i].forEachIndexed { j, linha ->
                        canvas.drawText(linha, x + 6f, y + 15f + j * 13.5f, paintCelula)
                    }
                    x += larguras[i]
                }
                y += alturaLinha
            }
            desenharLinha(tabela.cabecalho, cabecalho = true, alternada = false)
            tabela.linhas.forEachIndexed { i, linha ->
                desenharLinha(linha, cabecalho = false, alternada = i % 2 == 1)
            }
            if (tabela.nota.isNotBlank()) texto(tabela.nota, pSub, 14.5f, 5f)
        }
        fun figuraPdf() {
            val f = ferramentas ?: return
            secao("Figura para enxergar o tema")
            texto(f.figuraTitulo, pConceito, 16f, 4f)
            garantir(252f)
            val pFundoFig = Paint().apply { color = 0xFFFBF8F0.toInt() }
            val pBordaFig = Paint().apply { color = 0xFFD8D2C0.toInt(); style = Paint.Style.STROKE; strokeWidth = 0.9f }
            canvas.drawRoundRect(android.graphics.RectF(margem, y, margem + larguraTexto, y + 238f),
                12f, 12f, pFundoFig)
            canvas.drawRoundRect(android.graphics.RectF(margem, y, margem + larguraTexto, y + 238f),
                12f, 12f, pBordaFig)
            desenharFiguraPdf(canvas, tema.id, margem + 14f, y + 10f, larguraTexto - 28f, 218f)
            y += 238f
            texto(f.figuraLegenda, pCorpo, 15.5f, 8f)
            texto("Descrição da figura: ${f.figuraDescricao}", pSub, 14.5f, 4f)
        }

        cabecalhoRodape()
        texto(tema.titulo, pTitulo, 25f)
        texto("Semana ${tema.semana} do ciclo · ${tema.disciplina}" +
            if (tema.bloco.isNotBlank()) " · ${tema.bloco}" else "", pSub, 15f, 4f)
        texto("Padrão de referência: editais EBTT de Institutos Federais " +
            "(banca mais frequente: AOCP) e questões reais de IF do banco do app.",
            pSub, 15f, 2f)
        if (tema.referencia.isNotBlank()) {
            secao("Onde cai no padrão dos editais")
            texto(tema.referencia, pCorpo, 15.5f, 4f)
        }
        if (tema.banca.isNotEmpty()) {
            secao("O que a banca cobra")
            tema.banca.forEach { texto("•  $it", pCorpo, 15.5f, 3f) }
        }
        figuraPdf()
        if (tema.conceitos.isNotEmpty()) {
            secao("Conceitos-chave")
            tema.conceitos.forEach { c ->
                if (c.titulo.isNotBlank()) texto(c.titulo, pConceito, 16f, 10f)
                if (c.texto.isNotBlank()) texto(c.texto, pCorpo, 15.5f, 2f)
            }
        }
        if (tabelas.isNotEmpty()) {
            secao("Tabelas comparativas")
            tabelas.forEach { tabelaPdf(it) }
        }
        if (ferramentas != null) {
            secao("Mapa do tema")
            texto(ferramentas.mapa.joinToString("  →  "), pCorpo, 15.5f, 4f)
            secao("Explique como se fosse para um aluno (Feynman)")
            ferramentas.feynman.forEach { texto("•  $it", pCorpo, 15.5f, 3f) }
            secao("Frase-âncora")
            texto(ferramentas.mnemonico, pCorpo, 15.5f, 4f)
        }
        if (tema.pegadinhas.isNotEmpty()) {
            secao("Pegadinhas de prova")
            tema.pegadinhas.forEach { texto("•  $it", pCorpo, 15.5f, 3f) }
        }
        if (tema.resumo.isNotBlank()) {
            secao("Resumo de 1 página")
            texto(tema.resumo, pCorpo, 15.5f, 4f)
        }
        if (tema.videos.isNotEmpty()) {
            secao("Videoaulas curadas")
            tema.videos.forEach { v ->
                texto("•  ${v.titulo}" + if (v.canal.isNotBlank()) " — ${v.canal}" else "",
                    pCorpo, 15.5f, 3f)
                texto(v.url, pSub, 14f, 1f)
            }
        }
        if (tema.flashcards.isNotEmpty()) {
            secao("Flashcards do tema")
            tema.flashcards.forEachIndexed { i, c ->
                texto("${i + 1}. ${c.frente}", pConceito, 16f, 8f)
                texto(c.verso, pCorpo, 15.5f, 2f)
            }
        }
        doc.finishPage(page)

        val pasta = File(ctx.cacheDir, "fichas").apply { mkdirs() }
        val arquivo = File(pasta, "ficha-${tema.id}.pdf")
        FileOutputStream(arquivo).use { doc.writeTo(it) }
        return arquivo
    } catch (e: Exception) {
        return null
    } finally {
        try { doc.close() } catch (e: Exception) { /* já fechado */ }
    }
}

// Mesmas figuras da ficha nativa, desenhadas no canvas do PDF (fundo claro).
private fun desenharFiguraPdf(canvas: android.graphics.Canvas, temaId: String,
                              x0: Float, y0: Float, w: Float, h: Float) {
    val verde = 0xFF14532D.toInt(); val verdeVivo = 0xFF0D7A4A.toInt()
    val petrol = 0xFF0F4C5C.toInt(); val dourado = 0xFFC9A961.toInt()
    val textoCor = 0xFF1C1C1A.toInt(); val suave = 0xFF5F5F5A.toInt()
    fun paint(cor: Int, tamanho: Float = 10f, bold: Boolean = false,
              align: Paint.Align = Paint.Align.CENTER,
              style: Paint.Style = Paint.Style.FILL): Paint = Paint().apply {
        color = cor; textSize = tamanho; isFakeBoldText = bold
        textAlign = align; this.style = style; isAntiAlias = true
    }
    fun rotulo(texto: String, x: Float, y: Float, tamanho: Float = 10f,
               cor: Int = textoCor, bold: Boolean = false,
               align: Paint.Align = Paint.Align.CENTER) {
        canvas.drawText(texto, x, y + tamanho * 0.35f, paint(cor, tamanho, bold, align))
    }
    fun linha(xa: Float, ya: Float, xb: Float, yb: Float, cor: Int, largura: Float = 1f) {
        canvas.drawLine(xa, ya, xb, yb,
            paint(cor).apply { strokeWidth = largura; strokeCap = Paint.Cap.ROUND })
    }
    when (temaId) {
        "s1-genetica-mendel" -> {
            val gametas = listOf("AB", "Ab", "aB", "ab")
            val gx = x0 + w * 0.11f; val gy = y0 + h * 0.11f
            val celL = (w * 0.89f) / 4f; val celA = (h * 0.89f) / 4f
            gametas.forEachIndexed { j, g ->
                rotulo(g, gx + celL * (j + 0.5f), gy - h * 0.045f, 11f, textoCor, bold = true)
            }
            gametas.forEachIndexed { i, gLinha ->
                rotulo(gLinha, x0 + w * 0.05f, gy + celA * (i + 0.5f), 11f, textoCor, bold = true)
                gametas.forEachIndexed { j, gColuna ->
                    val genotipo = genotipoPunnett(gLinha, gColuna)
                    val x = gx + celL * j; val y = gy + celA * i
                    canvas.drawRect(x, y, x + celL, y + celA,
                        paint(corFenotipo(genotipo).toArgb()))
                    canvas.drawRect(x, y, x + celL, y + celA,
                        paint(suave, style = Paint.Style.STROKE).apply { strokeWidth = 0.8f })
                    rotulo(genotipo, x + celL / 2f, y + celA / 2f, 10.5f, textoCor,
                        bold = genotipo == "aabb")
                }
            }
        }
        "s1-biologia-celular" -> {
            val meio = y0 + h * 0.52f; val banda = h * 0.30f
            val topo = meio - banda / 2f; val base = meio + banda / 2f
            val raio = w * 0.015f
            var x = x0 + raio * 1.4f
            while (x < x0 + w - raio) {
                canvas.drawCircle(x, topo, raio, paint(verdeVivo))
                canvas.drawCircle(x, base, raio, paint(verdeVivo))
                linha(x - raio * 0.5f, topo + raio, x - raio * 0.8f, meio - 2f, suave, 0.8f)
                linha(x + raio * 0.5f, topo + raio, x + raio * 0.8f, meio - 2f, suave, 0.8f)
                linha(x - raio * 0.5f, base - raio, x - raio * 0.8f, meio + 2f, suave, 0.8f)
                linha(x + raio * 0.5f, base - raio, x + raio * 0.8f, meio + 2f, suave, 0.8f)
                x += raio * 2.9f
            }
            listOf(0.44f, 0.52f, 0.84f).forEach { fx ->
                canvas.drawCircle(x0 + w * fx, meio - banda * 0.18f, raio * 0.95f, paint(dourado))
                canvas.drawCircle(x0 + w * fx + raio, meio + banda * 0.18f, raio * 0.95f, paint(dourado))
            }
            canvas.drawOval(android.graphics.RectF(x0 + w * 0.24f, base + raio * 0.4f,
                x0 + w * 0.37f, base + raio * 0.4f + h * 0.09f), paint(dourado))
            val gx = x0 + w * 0.185f
            canvas.drawRoundRect(android.graphics.RectF(gx - w * 0.028f, topo - h * 0.05f,
                gx + w * 0.028f, base + h * 0.05f), 8f, 8f, paint(petrol))
            linha(gx, topo - h * 0.05f, gx, y0 + h * 0.20f, verdeVivo, 1.4f)
            linha(gx, y0 + h * 0.20f, gx - w * 0.045f, y0 + h * 0.13f, verdeVivo, 1.4f)
            linha(gx, y0 + h * 0.20f, gx + w * 0.045f, y0 + h * 0.13f, verdeVivo, 1.4f)
            listOf(gx - w * 0.045f, gx, gx + w * 0.045f).forEach { cx ->
                canvas.drawCircle(cx, y0 + h * 0.115f, raio * 1.15f, paint(dourado))
            }
            val px = x0 + w * 0.63f
            canvas.drawRoundRect(android.graphics.RectF(px, topo - h * 0.07f,
                px + w * 0.10f, base + h * 0.07f), 9f, 9f, paint(petrol))
            linha(px + w * 0.05f, topo - h * 0.07f, px + w * 0.05f, base + h * 0.07f,
                0xFFFFFFFF.toInt(), 3f)
            rotulo("glicocálix", gx, y0 + h * 0.045f, 10f, textoCor, bold = true)
            rotulo("meio extracelular", x0 + w - 3f, y0 + h * 0.045f, 9.5f, suave,
                align = Paint.Align.RIGHT)
            rotulo("bicamada", x0 + 3f, meio, 9.5f, textoCor, bold = true, align = Paint.Align.LEFT)
            rotulo("proteína integral", px + w * 0.115f, meio - h * 0.04f, 9.5f, textoCor,
                bold = true, align = Paint.Align.LEFT)
            rotulo("proteína periférica", x0 + w * 0.305f, y0 + h * 0.94f, 9.5f, textoCor, bold = true)
            linha(x0 + w * 0.305f, base + h * 0.10f, x0 + w * 0.305f, y0 + h * 0.895f, suave, 0.8f)
            rotulo("colesterol", x0 + w * 0.52f, y0 + h * 0.94f, 9.5f, textoCor, bold = true)
            linha(x0 + w * 0.52f, meio + banda * 0.22f, x0 + w * 0.52f, y0 + h * 0.895f, suave, 0.8f)
            rotulo("citoplasma", x0 + w - 3f, y0 + h * 0.94f, 9.5f, suave, align = Paint.Align.RIGHT)
        }
        "s1-lei-11892" -> {
            val barraY = y0 + h * 0.06f; val barraA = h * 0.17f
            val seg50 = w * 0.50f; val seg20 = w * 0.20f
            canvas.drawRoundRect(android.graphics.RectF(x0, barraY, x0 + seg50, barraY + barraA),
                8f, 8f, paint(verde))
            canvas.drawRect(x0 + seg50, barraY, x0 + seg50 + seg20, barraY + barraA, paint(dourado))
            canvas.drawRoundRect(android.graphics.RectF(x0 + seg50 + seg20, barraY,
                x0 + w, barraY + barraA), 8f, 8f, paint(0xFFD8D2C0.toInt()))
            rotulo("≥50%", x0 + seg50 / 2f, barraY + barraA / 2f, 13f, 0xFFFFFFFF.toInt(), bold = true)
            rotulo("≥20%", x0 + seg50 + seg20 / 2f, barraY + barraA / 2f, 11f, 0xFF3A2C05.toInt(), bold = true)
            rotulo("demais", x0 + seg50 + seg20 + (w - seg50 - seg20) / 2f,
                barraY + barraA / 2f, 10f, textoCor)
            rotulo("técnico nível médio", x0 + seg50 / 2f, barraY + barraA + h * 0.055f, 9.5f)
            rotulo("licenciatura", x0 + seg50 + seg20 / 2f, barraY + barraA + h * 0.055f, 9.5f)
            rotulo("sem % fixo", x0 + seg50 + seg20 + (w - seg50 - seg20) / 2f,
                barraY + barraA + h * 0.055f, 9.5f)
            fun caixa(textoCaixa: String, centroX: Float, centroY: Float,
                      largura: Float, altura: Float, fundo: Int, borda: Int) {
                val ret = android.graphics.RectF(centroX - largura / 2f, centroY - altura / 2f,
                    centroX + largura / 2f, centroY + altura / 2f)
                canvas.drawRoundRect(ret, 9f, 9f, paint(fundo))
                canvas.drawRoundRect(ret, 9f, 9f,
                    paint(borda, style = Paint.Style.STROKE).apply { strokeWidth = 1.1f })
                rotulo(textoCaixa, centroX, centroY, 11f, textoCor, bold = true)
            }
            val ifY = y0 + h * 0.56f; val baixoY = y0 + h * 0.86f
            caixa("Instituto Federal", x0 + w / 2f, ifY, w * 0.46f, h * 0.15f,
                0xFFDCE9E4.toInt(), petrol)
            linha(x0 + w / 2f, ifY + h * 0.075f, x0 + w / 2f, y0 + h * 0.71f, suave)
            linha(x0 + w * 0.27f, y0 + h * 0.71f, x0 + w * 0.73f, y0 + h * 0.71f, suave)
            linha(x0 + w * 0.27f, y0 + h * 0.71f, x0 + w * 0.27f, baixoY - h * 0.075f, suave)
            linha(x0 + w * 0.73f, y0 + h * 0.71f, x0 + w * 0.73f, baixoY - h * 0.075f, suave)
            caixa("Reitoria", x0 + w * 0.27f, baixoY, w * 0.36f, h * 0.15f,
                0xFFDCE9DC.toInt(), verde)
            caixa("Campi", x0 + w * 0.73f, baixoY, w * 0.36f, h * 0.15f,
                0xFFF5EAD0.toInt(), dourado)
        }
        "s1-bioquimica-enzimas" -> {
            val px0 = x0 + w * 0.15f; val px1 = x0 + w * 0.97f
            val py0 = y0 + h * 0.12f; val py1 = y0 + h * 0.84f
            fun px(s: Float) = px0 + (s / 10f) * (px1 - px0)
            fun py(v: Float) = py1 - (v / 1.15f) * (py1 - py0)
            linha(px0, py1, px1, py1, suave)
            linha(px0, py1, px0, py0 - h * 0.04f, suave)
            rotulo("v", px0 - w * 0.055f, py0 - h * 0.02f, 12f, textoCor, bold = true)
            rotulo("[S]", px1 - w * 0.02f, py1 + h * 0.07f, 11f, textoCor, bold = true)
            val tracejado = paint(suave, style = Paint.Style.STROKE).apply {
                strokeWidth = 1f
                pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f, 5f), 0f)
            }
            canvas.drawLine(px0, py(1f), px1, py(1f), tracejado)
            rotulo("Vmax", px0 - w * 0.055f, py(1f), 9.5f, textoCor, bold = true)
            fun curva(vmax: Float, km: Float, cor: Int) {
                val caminho = android.graphics.Path()
                var s = 0f
                while (s <= 10.01f) {
                    val v = vmax * s / (km + s)
                    if (s == 0f) caminho.moveTo(px(s), py(v)) else caminho.lineTo(px(s), py(v))
                    s += 0.1f
                }
                canvas.drawPath(caminho, paint(cor, style = Paint.Style.STROKE).apply {
                    strokeWidth = 2.4f; strokeCap = Paint.Cap.ROUND
                })
            }
            curva(0.55f, 1f, petrol)
            curva(1f, 3f, 0xFFB8860B.toInt())
            curva(1f, 1f, verdeVivo)
            listOf(1f to verdeVivo, 3f to 0xFFB8860B.toInt()).forEach { (km, cor) ->
                canvas.drawCircle(px(km), py(0.5f), 3.6f, paint(cor))
                canvas.drawLine(px(km), py(0.5f), px(km), py1,
                    paint(cor, style = Paint.Style.STROKE).apply {
                        strokeWidth = 0.9f
                        pathEffect = android.graphics.DashPathEffect(floatArrayOf(5f, 4f), 0f)
                    })
            }
            rotulo("Km", px(1f), py1 + h * 0.07f, 9.5f, verdeVivo, bold = true)
            rotulo("Km aparente ↑", px(3f) + w * 0.02f, py1 + h * 0.07f, 9.5f,
                0xFFB8860B.toInt(), bold = true, align = Paint.Align.LEFT)
            rotulo("sem inibidor", px1, py(0.91f) - h * 0.045f, 9.5f, verdeVivo,
                bold = true, align = Paint.Align.RIGHT)
            rotulo("competitiva", px1, py(0.77f) + h * 0.055f, 9.5f, 0xFFB8860B.toInt(),
                bold = true, align = Paint.Align.RIGHT)
            rotulo("não competitiva", px1, py(0.50f) - h * 0.045f, 9.5f, petrol,
                bold = true, align = Paint.Align.RIGHT)
        }
    }
}

// ---------- Aba Simulado ----------
@Composable
fun TelaSimulado(banco: List<Questao>, prefs: Prefs, margem: Dp,
                 iniciar: (List<Questao>, String) -> Unit) {
    val reais = banco.count { it.origem == "real" }
    var modo by remember { mutableStateOf(0) } // 0 diário, 1 completo
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = margem, vertical = Espaco.lg),
        verticalArrangement = Arrangement.spacedBy(Espaco.md)) {
        item {
            Text("Simulados", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(Espaco.xs))
            Text("Questões de provas reais primeiro, treino rotulado.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(Espaco.lg))
            Row {
                ChipPill("Diário", modo == 0) { modo = 0 }
                Spacer(Modifier.width(Espaco.sm))
                ChipPill("Completo", modo == 1) { modo = 1 }
            }
            Spacer(Modifier.height(Espaco.lg))
        }
        item {
            if (modo == 0) {
                Cartao(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconeCirculo(Icons.Filled.Bolt, MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.onPrimaryContainer, 48)
                        Spacer(Modifier.width(Espaco.lg))
                        Column(Modifier.weight(1f)) {
                            Text("Simulado diário", style = MaterialTheme.typography.titleLarge,
                                maxLines = 1)
                            Text("20 questões · meta de 40 min",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(Espaco.lg))
                    ComposicaoBarra(listOf(
                        "Biologia" to 12, "Português" to 3, "Legislação" to 2, "Pedagógicos" to 3))
                    Spacer(Modifier.height(Espaco.lg))
                    BotaoPrimario("Começar diário", Icons.Filled.PlayArrow,
                        { iniciar(selecionar(banco, prefs, true), "Simulado diário") },
                        Modifier.fillMaxWidth())
                }
            } else {
                Cartao(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconeCirculo(Icons.Filled.Assignment, MaterialTheme.colorScheme.secondaryContainer,
                            MaterialTheme.colorScheme.onSecondaryContainer, 48)
                        Spacer(Modifier.width(Espaco.lg))
                        Column(Modifier.weight(1f)) {
                            Text("Simulado completo", style = MaterialTheme.typography.titleLarge,
                                maxLines = 1)
                            Text("60 questões · formato do edital",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(Espaco.lg))
                    ComposicaoBarra(listOf(
                        "Biologia" to 30, "Português" to 10, "Legislação" to 10, "Pedagógicos" to 10))
                    Spacer(Modifier.height(Espaco.lg))
                    BotaoPrimario("Começar completo", Icons.Filled.PlayArrow,
                        { iniciar(selecionar(banco, prefs, false), "Simulado completo") },
                        Modifier.fillMaxWidth())
                }
            }
        }
        item {
            Spacer(Modifier.height(Espaco.sm))
            TituloSecao("Banco de questões")
            Spacer(Modifier.height(Espaco.sm))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Espaco.md)) {
                Metrica("${banco.size}", "no total", Modifier.weight(1f))
                Metrica("$reais", "provas reais", Modifier.weight(1f))
                Metrica("${banco.size - reais}", "de treino", Modifier.weight(1f))
            }
            Spacer(Modifier.height(Espaco.lg))
            Cartao(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Lightbulb, null,
                        tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(Espaco.md))
                    Text("Marque \"foi chute\" com honestidade: o histórico separa acerto sólido de sorte.",
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(Espaco.lg))
        }
    }
}

@Composable
fun Metrica(valor: String, rotulo: String, modifier: Modifier = Modifier) {
    Cartao(modifier) {
        Text(valor, style = MaterialTheme.typography.headlineSmall, maxLines = 1)
        Text(rotulo, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun ComposicaoBarra(partes: List<Pair<String, Int>>) {
    val cores = listOf(Color(0xFF1E7A4C), Color(0xFFC9A961), Color(0xFF2E6E82), Color(0xFF8FAE94))
    val total = partes.sumOf { it.second }.toFloat()
    Column {
        Row(Modifier.fillMaxWidth().height(Espaco.sm).clip(CircleShape)) {
            partes.forEachIndexed { i, (_, n) ->
                Box(Modifier.weight(n / total).fillMaxHeight().background(cores[i % cores.size]))
            }
        }
        Spacer(Modifier.height(Espaco.md))
        partes.forEachIndexed { i, (nome, n) ->
            Row(Modifier.fillMaxWidth().padding(vertical = Espaco.xs),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(Espaco.sm).clip(CircleShape).background(cores[i % cores.size]))
                Spacer(Modifier.width(Espaco.md))
                Text(nome, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("$n", style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ---------- Aba Histórico ----------
@Composable
fun TelaHistorico(prefs: Prefs, margem: Dp, irSimulado: () -> Unit) {
    val h = remember { prefs.historico() }
    if (h.length() == 0) {
        EstadoVazio(Icons.Filled.BarChart, "Ainda sem histórico",
            "Seu desempenho vai aparecer aqui depois do primeiro simulado.",
            "Fazer simulado diário", irSimulado)
        return
    }
    val porDisc = remember {
        val m = linkedMapOf<String, IntArray>()
        for (i in 0 until h.length()) {
            val o = h.optJSONObject(i) ?: continue
            val a = m.getOrPut(o.optString("disciplina", "Outra")) { IntArray(4) }
            a[0]++; if (o.optBoolean("acertou")) a[1]++
            if (!o.optBoolean("chute")) { a[3]++; if (o.optBoolean("acertou")) a[2]++ }
        }
        m
    }
    val porTema = remember {
        val m = linkedMapOf<String, IntArray>()
        for (i in 0 until h.length()) {
            val o = h.optJSONObject(i) ?: continue
            val a = m.getOrPut(o.optString("tema", "Sem tema")) { IntArray(2) }
            a[0]++; if (o.optBoolean("acertou") && !o.optBoolean("chute")) a[1]++
        }
        m.entries.sortedBy { it.value[1].toDouble() / it.value[0] }
    }
    val total = porDisc.values.sumOf { it[0] }
    val acertos = porDisc.values.sumOf { it[1] }
    val solidos = porDisc.values.sumOf { it[2] }
    val semChute = porDisc.values.sumOf { it[3] }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = margem, vertical = Espaco.lg),
        verticalArrangement = Arrangement.spacedBy(Espaco.md)) {
        item {
            Text("Histórico", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(Espaco.lg))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Espaco.md)) {
                Metrica("$total", "respondidas", Modifier.weight(1f))
                Metrica("${if (total > 0) acertos * 100 / total else 0}%", "de acerto", Modifier.weight(1f))
                Metrica("${if (semChute > 0) solidos * 100 / semChute else 0}%", "acerto sólido", Modifier.weight(1f))
            }
            Spacer(Modifier.height(Espaco.md))
            TituloSecao("Por disciplina")
        }
        items(porDisc.entries.toList()) { (disc, a) ->
            Cartao(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(disc, style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f), maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text("${a[1]}/${a[0]}", style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(Espaco.md))
                BarraPercentual(if (a[0] > 0) a[1].toFloat() / a[0] else 0f)
                Spacer(Modifier.height(Espaco.sm))
                Text("Sem chute: ${a[2]}/${a[3]} (${if (a[3] > 0) a[2] * 100 / a[3] else 0}%)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Spacer(Modifier.height(Espaco.sm))
            TituloSecao("Temas para reforçar")
            Text("Menor acerto sólido primeiro.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(porTema.take(12)) { (tema, a) ->
            Row(Modifier.fillMaxWidth().heightIn(min = Espaco.toqueMin).padding(vertical = Espaco.xs),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tema, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(Espaco.sm))
                    BarraPercentual(if (a[0] > 0) a[1].toFloat() / a[0] else 0f)
                }
                Spacer(Modifier.width(Espaco.lg))
                Text("${a[1]}/${a[0]}", style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item { Spacer(Modifier.height(Espaco.lg)) }
    }
}

@Composable
fun BarraPercentual(fracao: Float) {
    if (fracao <= 0f) {
        Box(Modifier.fillMaxWidth().height(Espaco.sm).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh))
    } else {
        LinearProgressIndicator(progress = { fracao.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(Espaco.sm).clip(CircleShape),
            color = VerdeVivo, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            strokeCap = StrokeCap.Round)
    }
}

// ---------- Aba Erros ----------
@Composable
fun TelaErros(banco: List<Questao>, prefs: Prefs, margem: Dp,
              iniciar: (List<Questao>, String) -> Unit, irSimulado: () -> Unit) {
    val ids = remember { prefs.idsErros() }
    val qs = remember { banco.filter { it.id in ids } }
    if (qs.isEmpty()) {
        EstadoVazio(Icons.Filled.CheckCircle, "Caderno vazio",
            "Nenhum erro por aqui. Questões erradas ou chutadas aparecem nesta lista.",
            "Fazer simulado diário", irSimulado)
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = margem, vertical = Espaco.lg),
        verticalArrangement = Arrangement.spacedBy(Espaco.md)) {
        item {
            Text("Caderno de erros", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(Espaco.xs))
            Text("${qs.size} ${if (qs.size == 1) "questão" else "questões"} para revisar.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(Espaco.lg))
            BotaoPrimario("Refazer até 20", Icons.Filled.Refresh,
                { iniciar(qs.shuffled().take(20), "Refazer erros") },
                Modifier.fillMaxWidth())
            Spacer(Modifier.height(Espaco.sm))
        }
        items(qs) { q ->
            Cartao(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconeCirculo(Icons.Filled.MenuBook, MaterialTheme.colorScheme.surface,
                        MaterialTheme.colorScheme.onSurfaceVariant, 40)
                    Spacer(Modifier.width(Espaco.md))
                    Column(Modifier.weight(1f)) {
                        Text(q.tema, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text("${q.disciplina} · ${if (q.origem == "real") q.fonte else "questão de treino"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(Espaco.md))
                Text(q.enunciado, style = MaterialTheme.typography.bodyMedium, maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item { Spacer(Modifier.height(Espaco.lg)) }
    }
}

// ---------- Quiz ----------
@Composable
fun Quiz(questoes: List<Questao>, titulo: String, prefs: Prefs, margem: Dp, sair: () -> Unit) {
    var idx by remember { mutableStateOf(0) }
    var escolha by remember { mutableStateOf<String?>(null) }
    var chute by remember { mutableStateOf(false) }
    var corrigida by remember { mutableStateOf(false) }
    var acertos by remember { mutableStateOf(0) }
    var chutes by remember { mutableStateOf(0) }
    var segundos by remember { mutableStateOf(0) }
    LaunchedEffect(idx < questoes.size) {
        while (idx < questoes.size) { delay(1000); segundos++ }
    }
    val letras = listOf("A", "B", "C", "D", "E")
    val tempo = "${segundos / 60}:${(segundos % 60).toString().padStart(2, '0')}"

    if (idx >= questoes.size) {
        ResultadoQuiz(acertos, questoes.size, chutes, tempo, sair)
        return
    }
    val q = questoes[idx]
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = margem, vertical = Espaco.md)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = sair) { Icon(Icons.Filled.Close, "Sair do simulado") }
                Column(Modifier.weight(1f)) {
                    Text(titulo, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text("Questão ${idx + 1} de ${questoes.size}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = Espaco.md, vertical = Espaco.sm),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Timer, null, Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(Espaco.sm))
                    Text(tempo, style = MaterialTheme.typography.labelLarge)
                }
            }
            Spacer(Modifier.height(Espaco.md))
            LinearProgressIndicator(progress = { (idx + 1f) / questoes.size },
                modifier = Modifier.fillMaxWidth().height(Espaco.sm).clip(CircleShape),
                color = VerdeVivo, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                strokeCap = StrokeCap.Round)
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = margem, vertical = Espaco.sm),
            verticalArrangement = Arrangement.spacedBy(Espaco.md)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Espaco.sm)) {
                    Box(Modifier.clip(CircleShape).background(
                        if (q.origem == "real") MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.tertiaryContainer)
                        .padding(horizontal = Espaco.md, vertical = Espaco.sm)) {
                        Text(if (q.origem == "real") "Prova real" else "Treino",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (q.origem == "real")
                                MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                    Box(Modifier.clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = Espaco.md, vertical = Espaco.sm)) {
                        Text(q.disciplina, style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
                Spacer(Modifier.height(Espaco.md))
                Text(q.tema, style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(Espaco.sm))
                Text(q.enunciado, style = MaterialTheme.typography.bodyLarge)
                if (q.origem == "real") {
                    Spacer(Modifier.height(Espaco.sm))
                    Text(q.fonte, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(Espaco.sm))
            }
            items(q.alternativas.indices.toList()) { i ->
                val letra = letras[i]
                val selecionada = escolha == letra
                val certa = corrigida && letra == q.resposta
                val errada = corrigida && selecionada && letra != q.resposta
                val fundo = when {
                    certa -> MaterialTheme.colorScheme.primaryContainer
                    errada -> MaterialTheme.colorScheme.errorContainer
                    selecionada -> MaterialTheme.colorScheme.secondaryContainer
                    else -> MaterialTheme.colorScheme.surfaceContainer
                }
                val borda = when {
                    certa -> VerdeVivo
                    errada -> MaterialTheme.colorScheme.error
                    selecionada -> MaterialTheme.colorScheme.secondary
                    else -> Color.Transparent
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Espaco.toqueMin)
                        .clip(MaterialTheme.shapes.large).background(fundo)
                        .border(1.dp, borda, MaterialTheme.shapes.large)
                        .clickable(enabled = !corrigida) { escolha = letra }
                        .padding(horizontal = Espaco.lg, vertical = Espaco.lg),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(32.dp).clip(CircleShape).background(
                        when {
                            certa -> VerdeVivo
                            errada -> MaterialTheme.colorScheme.error
                            selecionada -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.surface
                        }), contentAlignment = Alignment.Center) {
                        if (certa) Icon(Icons.Filled.Check, null, tint = Color.White,
                            modifier = Modifier.size(20.dp))
                        else if (errada) Icon(Icons.Filled.Close, null, tint = Color.White,
                            modifier = Modifier.size(20.dp))
                        else Text(letra, style = MaterialTheme.typography.titleSmall,
                            color = if (selecionada) Color.White
                                    else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(Espaco.lg))
                    Text(q.alternativas[i], style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f))
                }
            }
            if (corrigida) {
                item {
                    Spacer(Modifier.height(Espaco.xs))
                    Cartao(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (escolha == q.resposta) Icons.Filled.CheckCircle
                                 else Icons.Filled.Cancel, null,
                                tint = if (escolha == q.resposta) VerdeVivo
                                       else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(Espaco.md))
                            Text(if (escolha == q.resposta) "Você acertou"
                                 else "Gabarito: alternativa ${q.resposta}",
                                style = MaterialTheme.typography.titleMedium)
                        }
                        if (q.comentario.isNotBlank()) {
                            Spacer(Modifier.height(Espaco.md))
                            Text(q.comentario, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(Espaco.md)) }
        }
        Surface(color = MaterialTheme.colorScheme.background, tonalElevation = 0.dp) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = margem, vertical = Espaco.md)) {
                if (!corrigida) {
                    Row(Modifier.fillMaxWidth().heightIn(min = Espaco.toqueMin)
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { chute = !chute }
                        .padding(horizontal = Espaco.sm, vertical = Espaco.sm),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Casino, null, Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(Espaco.md))
                        Text("Foi chute", style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f))
                        Switch(checked = chute, onCheckedChange = { chute = it })
                    }
                    Spacer(Modifier.height(Espaco.md))
                    BotaoPrimario("Corrigir", Icons.Filled.FactCheck, {
                        corrigida = true
                        val ok = escolha == q.resposta
                        if (ok) acertos++
                        if (chute) chutes++
                        prefs.registrar(q, ok, chute)
                    }, Modifier.fillMaxWidth(), enabled = escolha != null)
                } else {
                    BotaoPrimario(
                        if (idx == questoes.size - 1) "Ver resultado" else "Próxima questão",
                        Icons.Filled.ArrowForward,
                        { idx++; escolha = null; chute = false; corrigida = false },
                        Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
fun ResultadoQuiz(acertos: Int, total: Int, chutes: Int, tempo: String, sair: () -> Unit) {
    val fracao = if (total > 0) acertos.toFloat() / total else 0f
    val corTrilha = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(Modifier.fillMaxSize().padding(horizontal = Espaco.xxl, vertical = Espaco.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(168.dp)) {
                val espessura = 16.dp.toPx()
                drawArc(color = corTrilha, startAngle = -90f, sweepAngle = 360f,
                    useCenter = false, style = Stroke(espessura, cap = StrokeCap.Round))
                drawArc(color = VerdeVivo, startAngle = -90f, sweepAngle = 360f * fracao,
                    useCenter = false, style = Stroke(espessura, cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$acertos/$total", style = MaterialTheme.typography.headlineMedium)
                Text("acertos", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(Espaco.xl))
        Text(when {
            fracao >= 0.8f -> "Excelente ritmo."
            fracao >= 0.6f -> "Bom caminho."
            fracao >= 0.4f -> "Base em construção."
            else -> "Cada erro vira revisão."
        }, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Espaco.sm))
        Text("Tempo $tempo · $chutes ${if (chutes == 1) "chute marcado" else "chutes marcados"}. " +
            "Erros e chutes estão no caderno de erros.",
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(Espaco.xxl))
        BotaoPrimario("Voltar", Icons.Filled.Home, sair, Modifier.fillMaxWidth())
    }
}

// ---------- Seletor de tema ----------
@Composable
fun SeletorTema(tema: String, mudar: (String) -> Unit) {
    var aberto by remember { mutableStateOf(false) }
    val icone = when (tema) {
        "claro" -> Icons.Filled.LightMode
        "escuro" -> Icons.Filled.DarkMode
        else -> Icons.Filled.BrightnessAuto
    }
    Box {
        IconButton(onClick = { aberto = true }) { Icon(icone, "Tema do aplicativo") }
        DropdownMenu(expanded = aberto, onDismissRequest = { aberto = false }) {
            listOf("auto" to "Automático", "claro" to "Claro", "escuro" to "Escuro")
                .forEach { (v, rotulo) ->
                    DropdownMenuItem(text = { Text(rotulo) },
                        leadingIcon = { Icon(when (v) {
                            "claro" -> Icons.Filled.LightMode
                            "escuro" -> Icons.Filled.DarkMode
                            else -> Icons.Filled.BrightnessAuto }, null) },
                        trailingIcon = { if (tema == v) Icon(Icons.Filled.Check, null) },
                        onClick = { mudar(v); aberto = false })
                }
        }
    }
}
