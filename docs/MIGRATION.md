# Migração para AkashicVoiceChat

Esta versão muda o canal Forge para `AkashicVoiceChat` e os contextos usados para autenticar clientes e agentes. Os números dos packets, o cabeçalho UDP e os formatos de áudio permanecem iguais. Clientes e servidores antigos não conseguem estabelecer novas sessões com esta versão.

## Antes da primeira inicialização

1. Pare os componentes e faça backup dos JARs, do mundo, das configurações e das permissões. Preserve os arquivos originais para reversão.
2. Copie os dados conforme a tabela. Se o destino já existir, compare os arquivos antes de substituir qualquer dado. Mantenha as restrições de acesso aos arquivos de credenciais.
3. Atualize as permissões, os addons e todos os componentes na mesma janela de manutenção. Remova do carregamento os JARs anteriores para evitar dois serviços disputando a mesma porta.

| Componente | Origem | Destino |
|---|---|---|
| Forge, cliente e servidor | `config/akashicvoice.cfg` | `config/akashicvoicechat.cfg` |
| Grupos do mundo Forge | `<mundo>/data/akashicvoice_groups.dat` | `<mundo>/data/akashicvoicechat_groups.dat` |
| Velocity, incluindo configurações, grupos e moderação | `plugins/akashicvoicegateway/` | `plugins/akashicvoicechatgateway/` |
| Paper | `plugins/AkashicVoiceBridge/` | `plugins/AkashicVoiceChatBridge/` |
| Permissões, inclusive negações explícitas | `akashicvoice.*` | Mesmo sufixo sob `akashicvoicechat.*` |
| Teclas personalizadas em `options.txt` | `key.akashicvoice.` | `key.akashicvoicechat.` |

O mod Forge traz sozinho a configuração, os grupos e as teclas quando os novos ainda não existem, e não altera os arquivos antigos. Nesses três casos a cópia manual só é necessária para trocar dados que já existem no destino. Velocity, Paper e permissões continuam manuais.

`serverMode` aceita agora maiúsculas e espaços. Um servidor que tinha `Agent` escrito assim abria o modo direto por engano e passa a usar o Gateway.

Recompile os addons com a [API atual](ADDON_API.md). A raiz Java passou de `dev.akashic.voice` para `dev.akashic.voicechat`. O subpacote redundante `.voice` foi removido. Os packets Forge ficam em `network.packets` e os de voz em `common`. As classes de packets agora têm o prefixo `AkashicVoiceChat`. O ID do Gateway é `akashicvoicechatgateway` e o ID da extensão Simple Voice Chat é `akashicvoicechat_bridge`. Mantenha a dependência externa `voicechat` no Paper.

## Verificação e reversão

Confirme o carregamento do mod `akashicvoicechat`, os grupos existentes, a moderação e as permissões. Verifique as rotas com `/avgateway status` e `/avbridge status`. Reconecte dois clientes e teste voz nos dois sentidos e após troca de servidor. Os comandos curtos foram mantidos.

Para reverter, pare os serviços e restaure em conjunto os JARs, permissões e dados do backup. As evidências e ferramentas de homologação do RC7 continuam vinculadas aos binários originais.

## Verificação local desta migração

Em 16 de dezembro de 2026, a compilação Forge e a dos seis módulos da plataforma passaram. A suíte da plataforma executou 188 testes em 44 classes, sem falhas ou testes ignorados, incluindo interoperabilidade com o agente Forge e reinício do Gateway. A matriz com JDK 8 compilou 185 fontes e passou nas 53 execuções. O teste OpenAL usou saída virtual.

A inspeção confirmou os metadados e as classes dos plugins, o bytecode Java 8 do mod e a presença das bibliotecas nativas. Sete testes de protocolo e criptografia foram repetidos com classes carregadas diretamente do JAR de distribuição. Os vetores de autenticação e sessão foram conferidos com uma implementação independente dos cálculos.

Durante a verificação, o teste de reinício leu a métrica antes da confirmação do agente. O teste agora aguarda essa confirmação. O encerramento do Gateway também aguarda até um segundo pela thread que recebe os datagramas para permitir a reutilização imediata da porta. A aprovação para uso em produção continua pendente de revisão independente e homologação com clientes reais.
