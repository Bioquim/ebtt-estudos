package com.miqueias.ebtt

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
    val prefs = remember { Prefs(ctx) }
    var aba by remember { mutableStateOf(0) }
    var sessao by remember { mutableStateOf<List<Questao>?>(null) }
    var tituloSessao by remember { mutableStateOf("") }
    fun iniciar(qs: List<Questao>, t: String) {
        if (qs.isEmpty()) return
        sessao = qs; tituloSessao = t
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
                                Triple("Simulado", Icons.Filled.Quiz, 1),
                                Triple("Histórico", Icons.Filled.BarChart, 2),
                                Triple("Erros", Icons.Filled.MenuBook, 3))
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
                        0 -> TelaHoje(prefs, margem,
                            comecarDiario = { iniciar(selecionar(banco, prefs, true), "Simulado diário") })
                        1 -> TelaSimulado(banco, prefs, margem, ::iniciar)
                        2 -> TelaHistorico(prefs, margem) { aba = 1 }
                        else -> TelaErros(banco, prefs, margem, ::iniciar) { aba = 1 }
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
fun TelaHoje(prefs: Prefs, margem: Dp, comecarDiario: () -> Unit) {
    val hoje = LocalDate.now()
    val tarefas = tarefasDoDia(hoje)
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
            Text("Semana ${semanaDoCiclo(hoje)} de 12 do ciclo · foco na objetiva",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(Espaco.lg))
            // Cartão principal: simulado do dia em 1 toque
            Card(shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                Column(
                    Modifier.background(Brush.linearGradient(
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
            LinearProgressIndicator(
                progress = { if (tarefas.isEmpty()) 0f else feitas.toFloat() / tarefas.size },
                modifier = Modifier.fillMaxWidth().height(Espaco.sm).clip(CircleShape),
                color = VerdeVivo, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                strokeCap = StrokeCap.Round)
            Spacer(Modifier.height(Espaco.sm))
        }
        items(tarefas) { tarefa ->
            val chave = "check-$hoje-${tarefa.titulo}"
            var feito by remember(refresh, chave) { mutableStateOf(prefs.getBool(chave)) }
            Cartao(Modifier.fillMaxWidth(), onClick = {
                feito = !feito; prefs.setBool(chave, feito); refresh++
            }) {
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
                        Text("${tarefa.detalhe} · ${tarefa.duracao}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(Espaco.sm))
                    Icon(if (feito) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                        if (feito) "Feito" else "Pendente",
                        tint = if (feito) VerdeVivo else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(28.dp))
                }
            }
        }
        item {
            Spacer(Modifier.height(Espaco.md))
            TituloSecao("Próximos dias")
        }
        items((1..6).toList()) { d ->
            val dia = hoje.plusDays(d.toLong())
            val sabado = dia.dayOfWeek == DayOfWeek.SATURDAY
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
    LinearProgressIndicator(progress = { fracao.coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth().height(Espaco.sm).clip(CircleShape),
        color = VerdeVivo, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        strokeCap = StrokeCap.Round)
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
