# AkashicMixer e recuperação de áudio

## Ajustar o volume

O AkashicMixer é opcional no cliente. Com a API v1 disponível, o AkashicVoiceChat registra o canal `voice`. Em **Opções → Música e sons**, abra o Mixer para ajustar a voz e o volume geral Akashic. A saída da voz também respeita o volume do Jade e o de cada jogador.

Por exemplo, 50% no Mixer geral, 50% no canal de voz e 100% no Jade resultam em 25% de ganho antes dos ajustes individuais e da distância. Silenciar o canal interrompe a reprodução das vozes. Para silenciar seu próprio microfone, use **N**. O Mixer recebe apenas uma estimativa agregada do nível de áudio para a opção de reduzir a música durante a fala.

## O que acontece quando o fone desconecta

O Minecraft mantém a propriedade do OpenAL. Ao trocar o contexto, descarta os identificadores antigos de fontes, filtros e efeitos, além dos quadros de voz pendentes. A reprodução aguarda duas observações do mesmo contexto antes de voltar.

| Situação | Quem atua |
| --- | --- |
| Mixer com `recoverEngine` ligado | O Mixer recupera o motor de som. A voz aguarda o retorno. |
| Mixer com `followDefaultDevice` ativo | O Mixer acompanha mudanças na saída padrão. |
| Sem a opção correspondente | O cliente de voz leva o som para a saída padrão do sistema sem reiniciar o motor (`OutputDeviceSwitch`, só no LWJGL 3). Se isso não for possível, reinicia o motor de som do Minecraft. |
| Hodgepodge com gerenciamento de saída | Leva o som para o novo dispositivo sem trocar o contexto. A voz continua. |
| Captura OpenAL sem amostras por dois segundos ou com dispositivo inválido | A leitura termina e a busca automática abre outro microfone, na voz e no teste local. |

O indicador de saída fica em **O → Configurações → Saída de áudio**. Se o som continuar indisponível, confira a saída padrão do sistema, o volume do Minecraft, o Mixer e o Jade. Um Mixer anterior a 27/12/2026 que anuncia recuperação automática e depois desativa internamente o monitor pode deixar a voz aguardando. Reiniciar o jogo com o fone conectado permite verificar esse caso.

## A voz não espera o jogo

A voz usa o mesmo OpenAL do Minecraft. Até 27/12/2026 ela parava durante o fim de cada tick, enquanto os outros mods rodavam, e também enquanto o Paulscode carregava um som, porque os dois usam a mesma trava. Travadas de 100 ms ou mais cortavam a voz.

| Situação (simulada, voz contínua) | Antes | Agora |
| --- | --- | --- |
| Fim de tick de 100 ms, uma vez por segundo | corte de 52 ms e 60 ms de atraso a mais | nada |
| Fim de tick de 500 ms, uma vez por segundo | 35% da voz perdida | nada |
| Fim de tick ocupado por 48 dos 50 ms | 30% da voz perdida | nada |
| Primeiro carregamento de sons grandes | corte de 168 ms | nada |

A pausa existia porque, no LWJGL 2, fechar o motor de som descarrega a biblioteca, e uma chamada feita nesse instante falha. No LWJGL 3 com OpenAL Soft (o do TEOF 7.9) a biblioteca continua carregada e uma chamada sem contexto não faz nada. `OpenAlTeardownSmoke` fecha e abre o motor centenas de vezes durante chamadas da voz. Uma execução avulsa mais longa fez 12.657 trocas sem falha. Em qualquer outra combinação, e enquanto a voz se recupera, a trava e a pausa continuam valendo (`OpenAlAccess.toleratesTeardown`).

Se mesmo assim sobrar fila depois de uma travada, a voz toca 1% mais rápido até voltar ao normal, sem pular nada (`BacklogTrim`).

No LWJGL 3, o microfone aberto pelo OpenAL também não espera o tick, continua durante um reinício do motor de som e é sempre fechado. Antes, um reinício feito por outro mod deixava o dispositivo aberto.

`/avstats` mostra na linha **Saída de som** quantos quadros de 20 ms não chegaram ao alto-falante, quantas travadas houve, a maior delas e quantas vezes o som do jogo reiniciou. Travadas do aparelho ou do driver de som não aparecem ali.

## Como o mod encontra o microfone

Com `captureBackend=auto`, a busca segue esta ordem e para no primeiro que abrir:

1. O microfone escolhido pelo jogador, mesmo que o Windows tenha mudado o número da porta USB no nome.
2. O padrão do sistema, pelo JavaSound e depois pelo OpenAL.
3. Os outros dispositivos, com os que têm nome de microfone primeiro e os aplicativos de celular por último.

| Situação | O que acontece |
| --- | --- |
| Nenhum microfone abre | A espera entre as buscas cresce: 3, 6, 15, 30 e 60 segundos. |
| O OpenAL falha | Ele fica em pausa por 2, 5 e depois 10 minutos, porque a tentativa segura o som do jogo. |
| Um dispositivo é conectado ou removido | A busca recomeça na hora, sem interromper uma fala. |
| O microfone escolhido estava ocupado ou ausente | O mod usa um substituto e tenta voltar ao escolhido após 30 segundos, com espera crescente até 5 minutos. |
| O dispositivo abre, mas fica 5 segundos sem enviar amostras | Ele é trocado e vai para o fim da fila: por 10 minutos se nunca enviou nada, por 1 minuto se já tinha funcionado. |
| Só existem Mixagem estéreo ou cabos de áudio virtuais | Nada é aberto. O jogador ainda pode escolher um deles no menu. |
| A Mixagem estéreo é o padrão do Windows, mas há outros dispositivos | O JavaSound não informa qual é o padrão, então o mod o respeita. Troque o padrão no Windows ou escolha o microfone no menu. |

Um microfone mudo continua enviando amostras, por isso o silêncio não provoca troca. A configuração salva nunca é alterada pela busca. Em modpacks, deixe `selectedMicMixer` vazio: o nome do microfone de quem montou o pacote não existe nos outros computadores.

A busca foi testada com dispositivos simulados (`MicAutoDetectSmoke` e `MicSupervisionSmoke`). Faltam os testes com microfones físicos no Windows e no Android.

## Auditoria de 16 de dezembro de 2026

A revisão local partiu de `3d85de6` e consultou a API do AkashicMixer em `dfd5272`. O código anterior podia disputar a reinicialização do som, reutilizar IDs de outro contexto, manter leituras sem amostras indefinidamente e encerrar a reprodução após falhas de inicialização. A revisão também trata a assinatura específica de exaustão de MemoryStack descrita em [F7](FIELD_EVIDENCE_2026-10.md). Falhas gerais de memória continuam sendo propagadas.

### Repetir os testes

- Compile com o wrapper e prepare o classpath Forge conforme [Build e QA](BUILD_AND_QA.md).
- Execute `tools/qa/OpenAlHotplugSmoke.java` com `tools/qa/run_mic_recovery_qa.py <rótulo> --all-smokes`, que usa o LWJGL 3 do modpack e `ALSOFT_DRIVERS=null`. O teste cria e destrói contextos reais com saída virtual. Verifica início sem dispositivo, seis trocas, preservação de outra fonte e rejeição de áudio antigo.
- Execute `tools/qa/MixerIntegrationSmoke.java` sem o Mixer. Em outro processo, adicione a API v1 e suas dependências ao classpath e passe o argumento `mixer`. O teste verifica ganho, mute, comunicação de nível e as duas opções de recuperação.
- Para validar em jogo, use dois clientes com fala contínua. Alterne fone USB, Bluetooth e alto-falantes, inclusive durante o teste de microfone. Repita com e sem o Mixer, com música tocando e com o canal silenciado. Confira se os sons do jogo continuam, se a voz retorna sem tocar falas antigas e se o microfone permanece mudo quando solicitado.

A verificação automatizada usa saída virtual e injeção de falhas. Faltam os testes com dispositivos físicos, o conjunto completo de mods, drivers de terceiros e Android. No LWJGL 2, a coordenação por tick cobre o monitor do Mixer analisado, e outros mods podem substituir o contexto fora desse intervalo.
