# AkashicMixer e recuperação de áudio

## Ajustar o volume

O AkashicMixer é opcional no cliente. Com a API v1 disponível, o AkashicVoiceChat registra o canal `voice`. Em **Opções → Música e sons**, abra o Mixer para ajustar a voz e o volume geral Akashic. A saída da voz também respeita o volume do Jade e o de cada jogador.

Por exemplo, 50% no Mixer geral, 50% no canal de voz e 100% no Jade resultam em 25% de ganho antes dos ajustes individuais e da distância. Silenciar o canal interrompe a reprodução das vozes. Para silenciar seu próprio microfone, use **N**. O Mixer recebe apenas uma estimativa agregada do nível de áudio para a opção de reduzir a música durante a fala.

## O que acontece quando o fone desconecta

O Minecraft mantém a propriedade do OpenAL. A voz pausa suas chamadas nativas durante os eventos de fim de tick em que o Mixer pode reiniciar o áudio. Ao trocar o contexto, descarta os identificadores antigos de fontes, filtros e efeitos, além dos quadros de voz pendentes. A reprodução aguarda duas observações do mesmo contexto antes de voltar.

| Situação | Quem atua |
| --- | --- |
| Mixer com `recoverEngine` ligado | O Mixer recupera o motor de som. A voz aguarda o retorno. |
| Mixer com `followDefaultDevice` ativo | O Mixer acompanha mudanças na saída padrão. |
| Sem a opção correspondente | O cliente de voz pode solicitar a reinicialização do motor de som do Minecraft após confirmar o problema. |
| Captura OpenAL sem amostras por dois segundos ou com dispositivo inválido | A leitura termina e a sessão de voz pode reabrir o microfone. O teste local de microfone pode precisar ser iniciado de novo. |

O indicador de saída fica em **O → Configurações → Saída de áudio**. Se o som continuar indisponível, confira a saída padrão do sistema, o volume do Minecraft, o Mixer e o Jade. Um Mixer que anuncia recuperação automática e depois desativa internamente o monitor pode deixar a voz aguardando. Reiniciar o jogo com o fone conectado permite verificar esse caso.

## Auditoria de 16 de dezembro de 2026

A revisão local partiu de `3d85de6` e consultou a API do AkashicMixer em `dfd5272`. O código anterior podia disputar a reinicialização do som, reutilizar IDs de outro contexto, manter leituras sem amostras indefinidamente e encerrar a reprodução após falhas de inicialização. A revisão também trata a assinatura específica de exaustão de MemoryStack descrita em [F7](FIELD_EVIDENCE_2026-10.md). Falhas gerais de memória continuam sendo propagadas.

### Repetir os testes

- Compile com o wrapper e prepare o classpath Forge conforme [Build e QA](BUILD_AND_QA.md).
- Execute `tools/qa/OpenAlHotplugSmoke.java` em um processo Java 8 isolado com os nativos LWJGL 2 e `ALSOFT_DRIVERS=null`. O teste cria e destrói contextos reais com saída virtual. Verifica início sem dispositivo, seis trocas, preservação de outra fonte e rejeição de áudio antigo.
- Execute `tools/qa/MixerIntegrationSmoke.java` sem o Mixer. Em outro processo, adicione a API v1 e suas dependências ao classpath e passe o argumento `mixer`. O teste verifica ganho, mute, comunicação de nível e as duas opções de recuperação.
- Para validar em jogo, use dois clientes com fala contínua. Alterne fone USB, Bluetooth e alto-falantes, inclusive durante o teste de microfone. Repita com e sem o Mixer, com música tocando e com o canal silenciado. Confira se os sons do jogo continuam, se a voz retorna sem tocar falas antigas e se o microfone permanece mudo quando solicitado.

A verificação automatizada usa saída virtual e injeção de falhas. Faltam os testes com dispositivos físicos, o conjunto completo de mods, drivers de terceiros e Android. A coordenação por tick cobre o monitor do Mixer analisado. Outros mods podem substituir o contexto fora desse intervalo.
