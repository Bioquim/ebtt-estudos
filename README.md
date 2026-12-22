# EBTT Estudos — app Android (APK)

App clean e offline para a preparação EBTT Biologia (IF Baiano/IFBA): cronograma do dia/semana com checklist, simulado diário (20 questões) e completo (60), timer, correção imediata comentada, marcação de chute, histórico por disciplina/tema e caderno de erros. Layout responsivo: coluna única no celular, largura limitada e legível no tablet. Foco 100% na objetiva — prova didática fora desta fase.

## Banco de questões (`app/src/main/assets/questoes.json`, expansível)

- **212 questões de provas reais** de IFs (2009–2026), filtradas das 246 utilizáveis: excluídas 30 com gabarito sob ressalva/parcial e 4 dependentes de figura/tabela. Cada uma exibe banca, instituto, ano, número e status do gabarito.
- **240 questões de treino** autorais estilo AOCP, reaproveitadas dos Simulados IFF 01–04, com gabarito comentado e selo "TREINO" — nunca apresentadas como prova real.
- Para expandir: acrescente objetos ao JSON com os campos `id, origem (real|treino), fonte, disciplina, tema, enunciado, alternativas[5], resposta (A–E), comentario` e gere novo APK.

## Como gerar o APK (GitHub Actions, padrão do BiS)

Não há Java/Android SDK nesta máquina nem acesso autenticado ao GitHub, então o build roda no CI:

1. Crie um repositório novo no GitHub (ex.: `Bioquim/ebtt-estudos`) e suba o conteúdo desta pasta para a branch `main`.
2. O workflow `.github/workflows/build-apk.yml` dispara sozinho (ou rode manualmente em Actions → Build APK → Run workflow).
3. Baixe o artefato `ebtt-estudos-debug-apk` e instale o `app-debug.apk` no Poco e no tablet (permita instalar de fontes desconhecidas).

É APK debug (assinado com chave de debug), suficiente para uso pessoal. Para atualizar questões/cronograma, edite o JSON ou o `MainActivity.kt`, faça push e instale o novo APK por cima (histórico e checklist ficam, pois o `applicationId` não muda).

## Estrutura

- `app/src/main/java/com/miqueias/ebtt/MainActivity.kt` — app inteiro (Compose, sem dependências além do básico; histórico/checklist em SharedPreferences).
- `app/src/main/assets/questoes.json` — banco embutido.
- Cronograma em texto: `../cronograma-estudos-ebtt-2027.md`.
