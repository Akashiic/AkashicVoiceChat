# AkashicVoiceChat — resumo em português

Segure **X** para falar. O menu Jade abre com **O** por padrão. Em **Configurações → Tema dos ícones**, alterne entre **Brisa** (padrão, com contornos) e **Gelo** (ícones sólidos). Em janelas pequenas, o botão de configurações aparece como **Ajustes**. A escolha vale também para o HUD e fica salva neste cliente. Use **Todos** para buscar jogadores ou redefinir o volume individual. O volume e o silêncio de cada jogador ficam salvos em `config/akashicvoicechat-players.txt`.

**Java 21 (27/12/2026):** o mod agora é compilado para Java 21, o mesmo que o TEOF 7.9 exige. Ele não abre mais em Java 8. Configurações, protocolo e canal de rede não mudaram, então cliente e servidor podem ser atualizados em momentos diferentes.

Em **Configurações → Ambiente**, escolha **Desligado**, **Sutil**, **Natural** (padrão) ou **Cinema**. O eco só aparece em lugares fechados e grandes, como cavernas e salões. Árvores, varandas, casas e túneis ficam sem eco. Paredes e água abafam a voz de leve; para tirar só o efeito das paredes, use `voiceOcclusion=false`. Falta ouvir isso dentro do jogo. Detalhes em [`ENVIRONMENTAL_ACOUSTICS.md`](ENVIRONMENTAL_ACOUSTICS.md).

**Voz 3D (27/12/2026):** a direção e o volume por distância foram refeitos. A voz acompanha a imagem quadro a quadro, sai da boca do jogador, mantém esquerda e direita ao olhar para cima ou para baixo e some aos poucos no limite do alcance, sem corte. As configurações existentes continuam valendo; `distanceCurve=clear` é uma opção nova que deixa a voz distante mais audível. Medido em gravações com o OpenAL do TEOF 7.9; falta ouvir no jogo. Detalhes: [`SPATIAL_VOICE.md`](SPATIAL_VOICE.md).

**Voz sem picotes (27/12/2026):** a voz recebida agora toca no ritmo certo, com 60 a 100 ms de folga, e a ativação por voz e o aperte-para-falar não cortam mais o começo e o fim das palavras. O comando `/avstats` mostra os contadores no cliente. Testado só de forma automática; falta ouvir no jogo.

**Microfone (27/12/2026):** o mod agora tira ventilador, teclado e chiado da sua voz, e deixa todo mundo com volume parecido. As duas coisas vêm ligadas e podem ser desligadas em **Configurações**. Quem já tinha escolhido uma amplificação diferente de 100% continua com ela, e o ganho automático começa desligado. O teste de microfone toca a sua voz como os outros ouvem e diz o que está errado. Testado só de forma automática; falta ouvir no jogo. Detalhes em [`MICROPHONE.md`](MICROPHONE.md).

**Pacotes perdidos (27/12/2026):** quando a conexão de alguém perde pacotes, os trechos perdidos voltam dentro dos pacotes seguintes, a tempo de tocar no lugar certo. Na simulação, com 5% de perda, a voz que faltava caiu de 4,9% para 0,01%. Isso só liga na conexão que está perdendo e desliga sozinho, então quem tem internet boa não gasta nada a mais. Versões antigas continuam funcionando com as novas. Para desligar, use `lossRecovery=false`. Falta testar numa conexão ruim de verdade. Detalhes: [`LOSS_RECOVERY.md`](LOSS_RECOVERY.md).

**Saída de som (27/12/2026):** a voz não para mais quando o jogo trava no fim de um tick ou carrega um som pela primeira vez. Na simulação, uma travada de meio segundo por segundo cortava 35% da voz; agora não corta nada. O `/avstats` ganhou a linha **Saída de som**, que mostra o que se perder ali. Sem o AkashicMixer, trocar de fone também não reinicia mais o som do jogo. Testado só de forma automática; falta ouvir no jogo. Detalhes em [`AUDIO_RECOVERY.md`](AUDIO_RECOVERY.md).

**Revisão completa (27/12/2026):** todo o código foi lido e os erros encontrados foram corrigidos. Os principais: voz perdida em salas cheias pelo Gateway, jogador que ficava mudo para os outros depois de reconectar, tarefas que paravam até reiniciar o jogo, estalos com o ganho do microfone acima de 100% e grupos lidos enquanto mudavam. Configuração, teclas e grupos da época do nome AkashicVoice agora são trazidos sozinhos. Passou em todos os testes automáticos e num cliente e servidor reais no Java 21; falta testar com jogadores e microfones. A lista está no [CHANGELOG](../CHANGELOG.md).

**Issues #2, #4, #8 e #18 (27/12/2026):** a voz agora volta assim que você entra em outro servidor da rede, em vez de esperar até 14 segundos. `/avdebug` (servidor) e `/avstats` (cliente) mostram exatamente de qual código o jar foi feito. `/avvoice mute <jogador>` silencia a voz de alguém no servidor, e o silêncio continua valendo depois de reiniciar. Pedidos de grupo não mexem mais nos dados enquanto o mundo é salvo. No Android, o mod sempre tenta o microfone pelo OpenAL do launcher e avisa quando falta a permissão; a causa das 10 falhas antigas só um aparelho confirma. Testado de forma automática e num cliente e servidor de desenvolvimento; falta a rede real.

Para atualizar uma instalação existente, consulte o [guia de migração](MIGRATION.md). O histórico abaixo se refere ao RC7.

**Data:** 2026-10-04 · **Estado:** release candidate **RC7**, sem versão estável, sem deploy de produção aprovado.

Este é um resumo para o dono do projeto (Gabriel / `Akashiic`). Os documentos técnicos completos estão em inglês e são a referência: [`PROJECT_STATE.md`](PROJECT_STATE.md), [`HANDOFF.md`](HANDOFF.md), [`HOMOLOGATION.md`](HOMOLOGATION.md).

## O que é

Voice chat espacial (Opus) para Minecraft 1.7.10 / Forge 10.13.4.1614, derivado do ProxyChat (MIT, Julius Meinking) e reescrito para a Rede Akashic. Mod em Java 21, no cliente e no servidor; transporte UDP 24454 com HKDF-SHA-256 + AES-128-GCM; codec libopus nativo com Concentus como reserva. Os "companions" de Paper (1.21.1, Simple Voice Chat 2.6.20) e Velocity (4.0.0) ficam dentro do próprio projeto, na pasta `platform/`.

## Sobre a versão que você usa

O rótulo `0.1.0-alpha.5-akashic-voice.11+022dc1f922-dirty` **não identifica um build**: ele só diz "HEAD era o commit 022dc1f, com alterações não commitadas". Esse mesmo rótulo aparece no JAR de desenvolvimento e em RC1 a RC7. O JAR instalado no seu cliente Technic é o **RC7** (SHA-256 `c0f9d86c…eb081`, conferido por hash), e não o código do commit 022dc1f. Detalhes e tabela de hashes: [`VERSIONING_AND_PROVENANCE.md`](VERSIONING_AND_PROVENANCE.md).

## Onde o projeto está

- Portões automatizados (build, matriz Java 8, 186 testes da plataforma, mutações, verificação independente do selo): **todos PASS no RC7**, segundo os recibos de 2026-09-17. Eu **não reexecutei** esses testes nesta consolidação.
- Progresso estimado (julgamento, não medição): 99 % do escopo estável-v1 principal (RC5) e 97 % do escopo expandido com recursos premium (RC7). Meu parecer: tratar os 97 % como **limite superior** até triar os defeitos de campo abaixo.
- Nada está **aprovado ao vivo**. Faltam seis portões ao vivo (G1–G6): reinício controlado do backend, escuta com dois clientes via WAN, revisão acústica + escuta da redução de ruído e do AGC, aceitação em celular real, canário em produção, aceitação dos extras premium.

## O que os logs reais mostraram (154 logs de desktop, 59 de Android)

1. **Desktop:** depois de um recarregamento do sistema de som do Minecraft, as bibliotecas nativas do OpenAL ficam "desligadas" e falham a thread do microfone, a reprodução por quadro e a sonda de EFX (issue #3).
2. **Desktop:** 32 timeouts do servidor de voz perto de transferências de backend (issue #4); eventos de recuperação de saída em sessões comuns (issue #5).
3. **Android (aparelho real):** o mod carrega e autentica uma sessão local, mas **nenhum backend de captura abriu o microfone (10 de 10 sessões)** (issue #18); numa execução a thread de áudio morreu por `OutOfMemoryError: Out of stack space`, associado ao poll de saúde de saída do RC7 em ambiente LWJGL 3; a causa exata (hipótese H3, vazamento de `MemoryStack`) ainda não foi provada (issue #17).
4. Menores: `modern_fonts.json` ausente (#6); assinatura de OOM na thread de áudio (#7).

Os testes automatizados usam áudio falso/loopback e por isso não enxergaram nada disso. Análise completa: [`FIELD_EVIDENCE_2026-10.md`](FIELD_EVIDENCE_2026-10.md).

## Pesquisa em outros projetos do PC

Não existe pasta "Akashic Compatibility Lab". Os projetos relacionados encontrados (launcher Android, modpack Technic, world-firewall, Player-Backport usado como modelo de documentação etc.) estão em [`RELATED_PROJECTS.md`](RELATED_PROJECTS.md).

## O que fazer em seguida (ordem recomendada)

1. Identidade de build única (#2): feita em 27/12/2026. Reconstruir a partir de um commit limpo (#15).
2. Triar os defeitos de campo (#3, #4, #5, #7, #17, #18) com testes de regressão que usem o OpenAL real / LWJGL 3.
3. Itens herdados (#8): reverificados em 27/12/2026.
4. Só depois rodar os portões ao vivo G1–G6. Desde 27/12/2026 todos os testes ao vivo estão num checklist só, a issue #1; nenhum portão foi aprovado.

## Regras que continuam valendo

Sem tag de release nem afirmação de produção sem evidência; nenhum segredo (chaves, PSKs, host/porta de produção) em documentos ou issues; nunca resetar/limpar mudanças de outro trabalhador; revisão por um assistente não é revisão externa independente.

## Sobre este repositório

A pasta original `Desktop\Codex\Akashic Voice` **não foi alterada**. Este repositório contém o histórico completo (ProxyChat → Akashic Voice), um snapshot da árvore não commitada, o código-fonte do RC7, a documentação e o arquivo de evidências (handoffs e recibos JSON, sem JARs, com host/porta de produção redigidos). Os candidatos grandes (`audit/`, `dist/`) continuam apenas na pasta original; veja [`FRAGMENTATION_MAP.md`](FRAGMENTATION_MAP.md).
