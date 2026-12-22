package com.miqueias.ebtt

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.random.Random

// ---------- Modelo ----------
data class Questao(
    val id: String, val origem: String, val fonte: String, val disciplina: String,
    val tema: String, val enunciado: String, val alternativas: List<String>,
    val resposta: String, val comentario: String
)

fun carregarBanco(ctx: Context): List<Questao> {
    val arr = JSONArray()
    var parte = 1
    while (true) {
        val nome = "questoes-$parte.json"
        val txt = try {
            ctx.assets.open(nome).bufferedReader().readText()
        } catch (e: Exception) {
            break
        }
        val p = JSONArray(txt)
        for (j in 0 until p.length()) arr.put(p.getJSONObject(j))
        parte++
    }
    return (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        val alts = o.getJSONArray("alternativas")
        Questao(
            o.getString("id"), o.getString("origem"), o.getString("fonte"),
            o.getString("disciplina"), o.getString("tema"), o.getString("enunciado"),
            (0 until alts.length()).map { alts.getString(it) },
            o.getString("resposta"), o.getString("comentario")
        )
    }
}

// ---------- Persistência simples (offline) ----------
class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("ebtt", Context.MODE_PRIVATE)
    fun getBool(k: String) = p.getBoolean(k, false)
    fun getTema(): String = p.getString("tema", "auto") ?: "auto"
    fun setTema(v: String) = p.edit().putString("tema", v).apply()
    fun setBool(k: String, v: Boolean) = p.edit().putBoolean(k, v).apply()
    fun historico(): JSONArray = JSONArray(p.getString("historico", "[]"))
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
        for (i in 0 until h.length()) s.add(h.getJSONObject(i).getString("id"))
        return s
    }
    fun idsErros(): List<String> {
        // última tentativa de cada questão: errada ou chutada entra no caderno de erros
        val h = historico(); val ult = linkedMapOf<String, JSONObject>()
        for (i in 0 until h.length()) { val o = h.getJSONObject(i); ult[o.getString("id")] = o }
        return ult.values.filter { !it.getBoolean("acertou") || it.getBoolean("chute") }
            .map { it.getString("id") }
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

fun tarefasDoDia(data: LocalDate): List<String> {
    val sem = semanaDoCiclo(data)
    return when (data.dayOfWeek) {
        DayOfWeek.SATURDAY -> listOf("Sábado guardado — sem estudo. Feliz sábado!")
        DayOfWeek.SUNDAY -> listOf(
            "Data Science 9h–11h (compromisso fixo)",
            "Tarde: simulado completo de 60 questões (quinzenal) OU revisão do caderno de erros",
            "Planejar a semana e conferir o histórico por tema"
        )
        DayOfWeek.FRIDAY -> listOf(
            "Produção escrita: discursiva de EPT (30–40 linhas, tema sorteado) — 1h30",
            "Simulado diário: 20 questões em 40 min (app)",
            "Correção comentada + caderno de erros — 40 min",
            "Revisão espaçada (D+1, D+7, D+30) — 25 min",
            "Conferir histórico da semana: pior tema sem chute vira a próxima segunda"
        )
        else -> {
            val idx = when (data.dayOfWeek) {
                DayOfWeek.MONDAY -> 0; DayOfWeek.TUESDAY -> 1
                DayOfWeek.WEDNESDAY -> 2; else -> 3
            }
            listOf(
                "Teoria (semana $sem/12): ${CICLO[sem - 1][idx]} — 1h30 + resumo de 1 página",
                "Simulado diário: 20 questões em 40 min (app)",
                "Correção comentada + caderno de erros — 40 min",
                "Revisão espaçada (D+1, D+7, D+30) — 25 min"
            )
        }
    }
}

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

// ---------- UI ----------
// Identidade própria (verde-petróleo + dourado sobre marfim), sem o roxo padrão do Material.
private val Verde = Color(0xFF1F3D2E); private val Petroleo = Color(0xFF0F4C5C)
private val Dourado = Color(0xFFC9A961); private val Marfim = Color(0xFFF7F5EF)
private val esquemaClaro = lightColorScheme(
    primary = Verde, onPrimary = Color.White, secondary = Petroleo, onSecondary = Color.White,
    tertiary = Dourado, background = Marfim, onBackground = Color(0xFF2E2E2E),
    surface = Color.White, onSurface = Color(0xFF2E2E2E),
    surfaceVariant = Color(0xFFE9E7E1), onSurfaceVariant = Color(0xFF4A4A44),
    primaryContainer = Color(0xFFDCE8DD), onPrimaryContainer = Verde,
    secondaryContainer = Color(0xFFD7E6EC), onSecondaryContainer = Petroleo,
    outline = Color(0xFFB9BDB2))
private val esquemaEscuro = darkColorScheme(
    primary = Color(0xFFA7B89F), onPrimary = Color(0xFF12261B),
    secondary = Color(0xFF7FB3C8), onSecondary = Color(0xFF0A2E3A),
    tertiary = Dourado, background = Color(0xFF121814), onBackground = Color(0xFFE9E7E1),
    surface = Color(0xFF1B221D), onSurface = Color(0xFFE9E7E1),
    surfaceVariant = Color(0xFF242E27), onSurfaceVariant = Color(0xFFC4C9BE),
    primaryContainer = Color(0xFF2C4636), onPrimaryContainer = Color(0xFFDCE8DD),
    secondaryContainer = Color(0xFF1E4250), onSecondaryContainer = Color(0xFFD7E6EC),
    outline = Color(0xFF4A554C))
private val tipografia = Typography(
    headlineSmall = Typography().headlineSmall.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold),
    titleLarge = Typography().titleLarge.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold),
    bodyLarge = Typography().bodyLarge.copy(lineHeight = 26.sp),
    bodyMedium = Typography().bodyMedium.copy(lineHeight = 22.sp))

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val prefs = remember { Prefs(this) }
            var tema by remember { mutableStateOf(prefs.getTema()) }
            val escuro = when (tema) { "escuro" -> true; "claro" -> false; else -> isSystemInDarkTheme() }
            MaterialTheme(colorScheme = if (escuro) esquemaEscuro else esquemaClaro,
                typography = tipografia,
                shapes = Shapes(small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp))
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    App(tema) { novo -> tema = novo; prefs.setTema(novo) }
                }
            }
        }
    }
}

@Composable
fun App(tema: String, mudarTema: (String) -> Unit) {
    val ctx = LocalContext.current
    val banco = remember { carregarBanco(ctx) }
    val prefs = remember { Prefs(ctx) }
    var aba by remember { mutableStateOf(0) }
    var sessao by remember { mutableStateOf<List<Questao>?>(null) }
    var tituloSessao by remember { mutableStateOf("") }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val larguraMax = if (maxWidth > 700.dp) 760.dp else maxWidth
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.width(larguraMax).fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.School, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("EBTT Estudos", style = MaterialTheme.typography.headlineSmall)
                        Text("Biologia · IF Baiano / IFBA", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SeletorTema(tema, mudarTema)
                }
                val s = sessao
                if (s != null) {
                    Box(Modifier.weight(1f)) { Quiz(s, tituloSessao, prefs) { sessao = null } }
                } else {
                    Box(Modifier.weight(1f)) { when (aba) {
                        0 -> TelaHoje(prefs)
                        1 -> TelaSimulado(banco, prefs) { qs, t -> sessao = qs; tituloSessao = t }
                        2 -> TelaHistorico(prefs)
                        else -> TelaErros(banco, prefs) { qs, t -> sessao = qs; tituloSessao = t }
                    } }
                    NavigationBar {
                        val abas = listOf(
                            Triple("Hoje", Icons.Filled.Today, 0),
                            Triple("Simulado", Icons.Filled.Quiz, 1),
                            Triple("Histórico", Icons.Filled.BarChart, 2),
                            Triple("Erros", Icons.Filled.MenuBook, 3))
                        abas.forEach { (rotulo, icone, i) ->
                            NavigationBarItem(selected = aba == i, onClick = { aba = i },
                                icon = { Icon(icone, rotulo) }, label = { Text(rotulo) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TelaHoje(prefs: Prefs) {
    val hoje = LocalDate.now()
    var refresh by remember { mutableStateOf(0) }
    LazyColumn(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Semana ${semanaDoCiclo(hoje)}/12 do ciclo · $hoje", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
        }
        items(tarefasDoDia(hoje)) { tarefa ->
            val chave = "check-$hoje-$tarefa"
            var feito by remember(refresh) { mutableStateOf(prefs.getBool(chave)) }
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = feito, onCheckedChange = { feito = it; prefs.setBool(chave, it) })
                    Text(tarefa)
                }
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            Text("Semana inteira", fontWeight = FontWeight.Bold)
            (0..6).forEach { d ->
                val dia = hoje.plusDays(d.toLong())
                Text("• ${dia.dayOfWeek} $dia — ${tarefasDoDia(dia).first()}", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(12.dp))
            Text("Foco 100% na objetiva (Biologia + bloco comum). Prova didática só entra com edital publicado e classificação na objetiva.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun TelaSimulado(banco: List<Questao>, prefs: Prefs, iniciar: (List<Questao>, String) -> Unit) {
    val reais = banco.count { it.origem == "real" }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Banco: ${banco.size} questões — $reais de provas reais e ${banco.size - reais} de treino (rotuladas).",
            style = MaterialTheme.typography.bodyMedium)
        Button(onClick = { iniciar(selecionar(banco, prefs, true), "Simulado diário — 20 questões") },
            Modifier.fillMaxWidth()) { Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text("Simulado diário (20 questões · meta 40 min)") }
        OutlinedButton(onClick = { iniciar(selecionar(banco, prefs, false), "Simulado completo — 60 questões") },
            Modifier.fillMaxWidth()) { Text("Simulado completo (60 questões · formato IFF)") }
        Text("Diário: 12 Biologia (reais primeiro, fracos priorizados) + 3 Português + 2 Legislação + 3 Pedagógicos. " +
            "Marque \"foi chute\" com honestidade: o histórico separa acerto sólido de sorte.",
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun Quiz(questoes: List<Questao>, titulo: String, prefs: Prefs, sair: () -> Unit) {
    var idx by remember { mutableStateOf(0) }
    var escolha by remember { mutableStateOf<String?>(null) }
    var chute by remember { mutableStateOf(false) }
    var corrigida by remember { mutableStateOf(false) }
    var acertos by remember { mutableStateOf(0) }
    var segundos by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); segundos++ } }
    val letras = listOf("A", "B", "C", "D", "E")

    if (idx >= questoes.size) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Fim: $acertos/${questoes.size} acertos em ${segundos / 60}min${segundos % 60}s",
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Erros e chutes foram para a aba Erros. Anote o porquê de cada um hoje.")
            Button(onClick = sair) { Text("Voltar") }
        }
        return
    }
    val q = questoes[idx]
    LazyColumn(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("$titulo · ${idx + 1}/${questoes.size}", fontWeight = FontWeight.Bold)
                Text("${segundos / 60}:${(segundos % 60).toString().padStart(2, '0')}")
            }
            LinearProgressIndicator(progress = { (idx + 1f) / questoes.size }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            AssistChip(onClick = {}, label = {
                Text(if (q.origem == "real") "PROVA REAL · ${q.fonte}" else "TREINO · ${q.fonte}",
                    style = MaterialTheme.typography.labelSmall)
            })
            Text("${q.disciplina} — ${q.tema}", style = MaterialTheme.typography.labelMedium)
            Text(q.enunciado, style = MaterialTheme.typography.bodyLarge)
        }
        items(q.alternativas.indices.toList()) { i ->
            val letra = letras[i]
            val escuro = MaterialTheme.colorScheme.background.luminance() < 0.5f
            val cor = when {
                corrigida && letra == q.resposta -> if (escuro) Color(0xFF23402C) else Color(0xFFD9EAD3)
                corrigida && letra == escolha -> if (escuro) Color(0xFF4A2626) else Color(0xFFF4CCCC)
                escolha == letra -> MaterialTheme.colorScheme.secondaryContainer
                else -> MaterialTheme.colorScheme.surface
            }
            Card(Modifier.fillMaxWidth().clickable(enabled = !corrigida) { escolha = letra },
                colors = CardDefaults.cardColors(containerColor = cor)) {
                Text("$letra) ${q.alternativas[i]}", Modifier.padding(12.dp))
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = chute, onCheckedChange = { chute = it }, enabled = !corrigida)
                Text("Foi chute")
            }
            if (!corrigida) {
                Button(onClick = {
                    corrigida = true
                    val ok = escolha == q.resposta
                    if (ok) acertos++
                    prefs.registrar(q, ok, chute)
                }, enabled = escolha != null, modifier = Modifier.fillMaxWidth()) { Text("Corrigir") }
            } else {
                Text(if (escolha == q.resposta) "✓ Correta (${q.resposta})" else "✗ Errada — gabarito: ${q.resposta}",
                    fontWeight = FontWeight.Bold)
                Text(q.comentario, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Button(onClick = {
                    idx++; escolha = null; chute = false; corrigida = false
                }, Modifier.fillMaxWidth()) { Text(if (idx == questoes.size - 1) "Ver resultado" else "Próxima") }
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = sair) { Text("Sair do simulado") }
        }
    }
}

@Composable
fun TelaHistorico(prefs: Prefs) {
    val h = remember { prefs.historico() }
    val porDisc = remember {
        val m = linkedMapOf<String, IntArray>() // total, acertos, acertos sem chute, total sem chute
        for (i in 0 until h.length()) {
            val o = h.getJSONObject(i)
            val a = m.getOrPut(o.getString("disciplina")) { IntArray(4) }
            a[0]++; if (o.getBoolean("acertou")) a[1]++
            if (!o.getBoolean("chute")) { a[3]++; if (o.getBoolean("acertou")) a[2]++ }
        }
        m
    }
    val porTema = remember {
        val m = linkedMapOf<String, IntArray>()
        for (i in 0 until h.length()) {
            val o = h.getJSONObject(i)
            val a = m.getOrPut(o.getString("tema")) { IntArray(2) }
            a[0]++; if (o.getBoolean("acertou") && !o.getBoolean("chute")) a[1]++
        }
        m.entries.sortedBy { if (it.value[0] == 0) 1.0 else it.value[1].toDouble() / it.value[0] }
    }
    LazyColumn(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Desempenho por disciplina", fontWeight = FontWeight.Bold) }
        if (porDisc.isEmpty()) item { Text("Nenhuma questão respondida ainda. Faça o simulado diário.") }
        items(porDisc.entries.toList()) { (disc, a) ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(disc, fontWeight = FontWeight.Bold)
                    Text("${a[1]}/${a[0]} acertos (${if (a[0] > 0) a[1] * 100 / a[0] else 0}%) · sem chute: ${a[2]}/${a[3]} (${if (a[3] > 0) a[2] * 100 / a[3] else 0}%)")
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)); Text("Temas mais fracos (acerto sólido)", fontWeight = FontWeight.Bold) }
        items(porTema.take(15)) { (tema, a) ->
            Text("• $tema — ${a[1]}/${a[0]} sólidos", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun TelaErros(banco: List<Questao>, prefs: Prefs, iniciar: (List<Questao>, String) -> Unit) {
    val ids = remember { prefs.idsErros() }
    val qs = banco.filter { it.id in ids }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Caderno de erros: ${qs.size} questões (erradas ou chutadas na última tentativa).",
            fontWeight = FontWeight.Bold)
        if (qs.isNotEmpty()) {
            Button(onClick = { iniciar(qs.shuffled().take(20), "Refazer erros") }, Modifier.fillMaxWidth()) {
                Text("Refazer até 20 erros/chutes")
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(qs) { q ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp)) {
                            Text("${q.disciplina} — ${q.tema}", style = MaterialTheme.typography.labelMedium)
                            Text(q.enunciado.take(160) + "…", style = MaterialTheme.typography.bodySmall)
                            Text(if (q.origem == "real") q.fonte else "Questão de treino",
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SeletorTema(tema: String, mudar: (String) -> Unit) {
    var aberto by remember { mutableStateOf(false) }
    val icone = when (tema) { "claro" -> Icons.Filled.LightMode; "escuro" -> Icons.Filled.DarkMode; else -> Icons.Filled.BrightnessAuto }
    Box {
        IconButton(onClick = { aberto = true }) { Icon(icone, "Tema") }
        DropdownMenu(expanded = aberto, onDismissRequest = { aberto = false }) {
            listOf("auto" to "Automático", "claro" to "Claro", "escuro" to "Escuro").forEach { (v, rotulo) ->
                DropdownMenuItem(text = { Text(rotulo) },
                    leadingIcon = { Icon(when (v) { "claro" -> Icons.Filled.LightMode; "escuro" -> Icons.Filled.DarkMode; else -> Icons.Filled.BrightnessAuto }, null) },
                    trailingIcon = { if (tema == v) Icon(Icons.Filled.Check, null) },
                    onClick = { mudar(v); aberto = false })
            }
        }
    }
}
