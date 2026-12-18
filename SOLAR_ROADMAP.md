# Solar Client — Roadmap

> Documento de planejamento do fork não oficial baseado no Zalith Launcher 2.  
> Base: `51ad6fb6981445d9af6f782fcb96cae70f48bc89`, em 2026-12-18.

## Objetivo

Construir um launcher Android para Minecraft Java Edition com estabilidade, desempenho mensurável e compatibilidade verificada.

## Não objetivos desta fase

- Não prometer compatibilidade ou desempenho sem testes.
- Não alterar package, `applicationId`, nomes de módulos ou avisos legais.
- Não substituir o núcleo técnico sem aprovação.

## Linha de base

- Android/Kotlin, Jetpack Compose, Navigation 3, Hilt e coroutines.
- Módulos: `ZalithLauncher`, `LWJGL`, `LayerController`, `InputMap`, `ColorPicker`, `CardGrid`, `Terracotta`, `Guide` e `PetLib`.
- Configuração atual: `minSdk = 26` e `targetSdk = 34`; a documentação de build precisa ser alinhada.

## Prioridades

1. Integridade das versões e ciclo de vida de `TaskFlowExecutor`.
2. Startup, isolamento do cache temporário e medições de compatibilidade.
3. Roadmap, inventário de testes de UI e proposta de CI.

## Marcos

- **M1:** aprovar este roadmap e o escopo da identidade visual.
- **M2:** executar e revisar os testes de T1/T2, registrando os resultados.
- **M3:** adicionar testes de UI independentes após a revisão da T4.
- **M4:** medir compatibilidade de ABIs, runtimes Java, renderizadores, versões e loaders em dispositivos reais.
- **M5:** aprovar CI e verificações de release.

## Dependências

- T1/T2 estão nos PRs #2 e #3, abertos em rascunho; nenhum sucesso de teste é presumido.
- A T4 contém o inventário e a proposta de CI publicados na Issue #1; workflows e componentes permanecem inalterados.
- Arquivos de núcleo, Gradle, renderizadores, JNI e workflows compartilhados exigem coordenação.
- Revisar os PRs upstream #2456, #2465, #2460 e #2441 antes de alterar áreas relacionadas.

## Matriz de compatibilidade

Todos os itens abaixo estão **A VALIDAR**:

- Versões e snapshots do Minecraft.
- Combinações de Forge, NeoForge, Fabric, Legacy Fabric, Quilt e OptiFine.
- Mods e modpacks.
- ABIs `arm64-v8a`, `armeabi-v7a`, `x86` e `x86_64`.
- Runtimes Java 8, 17, 21 e 25.
- Renderizadores NGGL4ES, GL4ES, KopperZink, MobileGlues, VirGL, Freedreno, Panfrost e plugins.
- Performance e memória em dispositivos reais.

## Critérios de aceite

- Registrar comandos, ambiente e resultados reais dos testes.
- Manter PRs pequenos e documentar arquivos, riscos e limitações.
- Não trabalhar diretamente na `main` nem sobrescrever alterações de outra IA.
