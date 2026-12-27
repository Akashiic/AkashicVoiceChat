<div align="center">

# AkashicVoiceChat

**Voz por proximidade, grupos e áudio espacial para Minecraft 1.7.10**

Forge 10.13.4.1614 · Java 21 · Opus 48 kHz · Rede Akashic

[Primeiros passos](#primeiros-passos) · [Migração](docs/MIGRATION.md) · [Compilação](#compilação) · [Documentação](#documentação)

<img src="docs/design/jade-06.png" alt="Conceito do menu Jade com grupo à esquerda, controles de voz por jogador à direita e ações rápidas abaixo" width="880">

*Jade 06 · Conceito visual aprovado para o menu de voz*

</div>

> [!IMPORTANT]
> **Já usa uma versão anterior?** O identificador do mod, o canal Forge e a autenticação mudaram. Faça backup e siga o [guia de migração](docs/MIGRATION.md) antes de abrir um mundo existente. Atualize clientes, servidores e integrações na mesma janela de manutenção.

## Primeiros passos

Para jogar em um servidor Forge ou Crucible em modo direto, use o mesmo JAR do AkashicVoiceChat no cliente e no servidor.

1. Coloque o JAR do mod na pasta `mods/` de cada instalação. Inicie o servidor e o cliente.
2. Libere a porta **24454/UDP** no servidor ou confira a porta definida em `config/akashicvoicechat.cfg`.
3. Entre no mundo, pressione **O** e confira o estado da conexão no canto superior direito. Em **Configurações**, selecione o microfone e confira a saída de áudio.
4. Segure **X** para falar com alguém próximo. Solte para encerrar a transmissão no modo padrão.

| Atalho padrão | Ação |
| :---: | --- |
| <kbd>O</kbd> | Abrir o menu Jade |
| <kbd>X</kbd> | Segurar para falar |
| <kbd>N</kbd> | Ativar ou desativar o microfone |

### Ajuste a conversa no Jade

O menu principal, os grupos, os convites, as configurações de áudio e o assistente de microfone usam o visual Jade. Nos grupos grandes, use as setas para ver mais jogadores. Passe o cursor sobre um nome abreviado no menu principal para conferir a identidade do jogador.

- **Vozes individuais** mostra até três jogadores. Abra **Todos** para pesquisar por nome ou UUID, silenciar uma pessoa ou restaurar o volume dela. Esses ajustes valem para a sessão atual.
- **Grupo** permite criar um grupo e convidar jogadores. **Qualidade** reúne os perfis de áudio e o filtro passa-altas.
- **Configurações → Tema dos ícones** alterna entre [Brisa](docs/design/brisa.svg), o padrão com contornos, e [Gelo](docs/design/gelo.svg), com símbolos sólidos. A escolha fica salva no cliente e também se aplica ao HUD.
- **Falar por toque** oferece um botão para manter pressionado. A validação em dispositivos móveis continua pendente.

O mundo permanece visível atrás do menu. Em contextos OpenGL 3.0 compatíveis, o desfoque entra em 180 ms. Em telas pequenas, procure **Ajustes** para abrir as configurações.

> [!NOTE]
> O atalho padrão para falar é **X**. Se o Minecraft já salvou outro atalho, você pode alterá-lo em **Opções → Controles**. A [homologação em jogo](docs/HOMOLOGATION.md) ainda está pendente.

### AkashicMixer e fones de ouvido

Com o [AkashicMixer](https://github.com/Akashiic/AkashicMixer) instalado no cliente, o canal de voz acompanha o volume geral Akashic e o controle de voz do Mixer. Silenciar esse canal afeta o que você ouve. Use **N** para silenciar o microfone. Veja [como funciona a recuperação de áudio](docs/AUDIO_RECOVERY.md) ao conectar ou desligar um fone.

## Para servidores

| Componente | Ambiente | Função |
| --- | --- | --- |
| Mod Forge | Minecraft 1.7.10 · Java 21 no cliente e no servidor | Voz local e servidor direto no Crucible |
| Gateway | Velocity 4.0.0 · Java 25 | Sessões UDP, grupos entre servidores, rádio e moderação |
| Bridge | Paper 1.21.1 · Java 21 | Integração bidirecional com a API pública do Simple Voice Chat |

Para redes com proxy, consulte o [guia da plataforma](platform/README.md). O cliente legado mantém as dependências modernas em módulos separados.

O áudio usa Opus mono a 48 kHz, quadros de 20 ms e taxa padrão de 48 kbit/s. No modo `auto`, o cliente prioriza libopus nativo e usa Concentus como alternativa. A sessão UDP usa AES-128-GCM. Em servidores offline, a confiança na identidade ainda depende do login do Minecraft. Mantenha os segredos de sessão e as chaves dos agentes fora dos logs. Consulte a [política de segurança](SECURITY.md).

## Compilação

Use o Gradle Wrapper na raiz do repositório com JDK 21. O mod Forge gera bytecode Java 21 e não abre em versões anteriores do Java. Confira os JDKs adicionais e os testes em [Build e QA](docs/BUILD_AND_QA.md).

```bash
# Mod Forge em build/libs/
./gradlew clean build

# Gateway, bridge e API de addons
./gradlew -p platform --console=plain build
```

Para instalar o mod, escolha o JAR de distribuição em `build/libs/`. Os arquivos com sufixos `-dev`, `-dev-preshadow` e `-sources` são destinados ao desenvolvimento.

## Documentação

| Objetivo | Referências |
| --- | --- |
| Acompanhar o projeto | [Estado atual](docs/PROJECT_STATE.md) · [Roadmap](docs/ROADMAP.md) · [Changelog](CHANGELOG.md) |
| Desenvolver integrações | [Arquitetura](docs/ARCHITECTURE.md) · [API de addons](docs/ADDON_API.md) · [Rádio](docs/RADIO.md) |
| Investigar problemas | [Auditoria](docs/AUDIT.md) · [Desempenho](docs/PERFORMANCE.md) · [Problemas conhecidos](docs/ISSUES_REGISTER.md) |
| Verificar versões | [Histórico](docs/HISTORY.md) · [Proveniência dos JARs](docs/VERSIONING_AND_PROVENANCE.md) · [Evidências](docs/evidence/INDEX.md) |
| Retomar o desenvolvimento | [Handoff](docs/HANDOFF.md) · [Continuidade](docs/CONTINUITY.md) · [Guia em português](docs/PT-BR_RESUMO.md) |

## Créditos e licença

Projeto de [Akashiic](https://github.com/Akashiic) para a Rede Akashic, derivado do [ProxyChat](https://github.com/Tony20494/ProxyChat) de Julius Meinking. O aviso original está preservado na [licença MIT](LICENSE).

O JAR inclui a licença BSD do Concentus e os avisos de `com.plasmoverse:opus-jni-rust:1.0.4` e libopus em `META-INF/licenses/`, além da licença BSD do RNNoise, cuja rede treinada vem no arquivo. A integração com Simple Voice Chat usa sua API pública.
