# Plano: Chat Family de Expo para Kotlin

Data: 27/12/2026. Arquivo local, não rastreado. Não incluir em commits.

## Objetivo

Reescrever o app em Kotlin, em `chatfamily/`, idêntico para quem usa, mas menor, mais rápido, com build melhor e sem os bugs encontrados.

## Decisões

| Tema | Decisão |
|---|---|
| Plataforma | Só Android |
| Identidade | Substitui o atual: `applicationId` e `namespace` `com.archieapps.chatapp`, nome "Chat Family" |
| Dados locais | Sem migração: não há produção. Banco novo e login do zero |
| Backend | Pode mudar. Expo sai por completo, sem período de transição |
| Push | Firebase direto (FCM HTTP v1) |
| Código Expo | Fica como referência até a paridade ser aprovada; removido na fase 9 |
| Git | Branch atual (`master`), sem coautor; commit só quando pedido |
| Código | Sem comentários |
| Interface | Sem rolagem horizontal no meio da tela |
| Entrega | Sideload, assinado com `release-chat-family.jks` |

Premissa: ninguém da família depende de dados do app atual. Se alguém depender, a fase 1 precisa ganhar uma migração antes da entrega.

## Referência medida

| | Expo hoje | Template Kotlin com R8 | Meta |
|---|---|---|---|
| APK release | 51,6 MB (só arm64) | 0,97 MB | até 8 MB |
| Bibliotecas nativas | 31,3 MB | cerca de 0,04 MB | sem biblioteca nativa grande |
| Bundle JS | 4,0 MB | não existe | não existe |
| Build release limpo | 8min17 | 1min21 | até 2 min |
| Testes | 151 passando | - | os 151 cenários portados, mais os dos bugs |

As metas são alvos, não medições. O template está vazio, e os dois builds disputaram CPU.

Metas de execução no Galaxy A55:
- Abrir na lista de conversas sem esperar a rede.
- Abertura a frio até a lista em até 430 ms, com ou sem latência de rede (Expo: 866 ms e 2.382 ms).
- Quadros na rolagem com mediana de até 8 ms e p90 de até 12 ms (Expo: 14 ms e 24 ms).
- Memória de até 120 MB na lista e 200 MB na conversa (Expo: 170 MB e 330 MB).

## Arquitetura

- **UI:** Compose com `foundation`, tema próprio a partir de `theme/tokens.ts`. Sem Material 3, que mudaria o visual e aumentaria o APK.
- **Navegação:** Navigation 3, já no template.
- **Estado:** um `ViewModel` por tela, `StateFlow` e modelos imutáveis.
- **Banco:** SQLite do sistema, WAL, uma conexão de escrita e leituras concorrentes. Sem Room nem KSP, para manter build e APK menores.
- **Rede:** OkHttp para HTTP e WebSocket, `kotlinx.serialization` para JSON.
- **Imagens:** Coil, decodificando no tamanho exibido.
- **Áudio:** um `MediaPlayer` compartilhado e `MediaRecorder`, ambos do sistema. Substitui a ideia inicial de Media3, que só somaria tamanho.
- **Criptografia:** AES-GCM, HKDF e PBKDF2 pelo sistema; X25519 por biblioteca Java pequena (Tink), pois o sistema só oferece isso nas versões novas.
- **Segredos:** cifrados com chave do Android Keystore.
- **Dependências:** injeção manual, sem Hilt.
- **minSdk 26** (Android 8). O Expo aceita 24; PBKDF2 com SHA-256 nativo exige 26.

Cuidado: `ON CONFLICT DO UPDATE` exige SQLite 3.24, que só vem no Android 11. O upsert de mensagens será leitura, mescla em Kotlin e gravação na mesma transação, o que também deixa a regra testável.

```
com.archieapps.chatapp
  app/        Application, MainActivity, navegação, dependências
  core/       crypto, database, network, realtime, storage, time
  data/       session, chats, messages, reactions, keys, media, members, sync
  push/       serviço do Firebase e notificações
  ui/         theme, icons, components e uma pasta por tela
```

## Contratos que não podem mudar

- AES-GCM com IV de 12 bytes, tag no fim do texto cifrado e base64 padrão.
- Compartilhamento de chave: X25519 efêmero, HKDF-SHA256 sem salt, info `e2e-keyshare-v1`, 32 bytes.
- Senha de backup: PBKDF2-SHA256, 600.000 iterações, salt de 16 bytes, verificador `e2e-pwd-verifier-v1`.
- Cursores `changed_after` e `changed_after_id` com o texto original do servidor, sem perder microssegundos.
- Janela de 1 hora para editar e apagar.
- Troca de senha de backup regrava as cópias antes de publicar a nova configuração e desfaz em caso de falha.

---

## Fase 0: preparação e linha de base (feita em 27/12/2026)

- [x] `applicationId`, `namespace` e pacotes trocados para `com.archieapps.chatapp`.
- [x] Assinatura lida de `local.properties`, apontando para a chave no cofre. Release sem chave falha.
- [x] R8, redução de recursos, `proguard-rules.pro` e só idioma `pt-BR`.
- [x] Sem backup, retrato, edge-to-edge, `adjustResize`, voltar preditivo desligado e esquema `chat://`.
- [x] Ícone adaptativo e splash `#1fa85c`.
- [x] Código de exemplo removido, junto com Material 3.
- [x] Vetores de criptografia e busca gerados pelo código TypeScript, em `app/src/test/resources`.
- [x] Medição do Expo no A55 e telas em claro e escuro.
- [ ] Endereço da API em `local.properties` (`API_BASE_URL` e `API_WS_URL`). Hoje usa `https://example.invalid`.
- [x] Telas que faltaram para a fase 4: criptografia, espera por aprovação, restauração de backup, convite e código da criança no claro, e amostras com fonte de 150%.
- [ ] Telas que faltam: formulários da administração, áudio, prévia e recorte de imagem. Capturar antes das fases 6 e 7.

### Linha de base do Expo no Galaxy A55 (Android 15)

| Medida | Resultado |
|---|---|
| Abertura a frio até a lista, API local | 866 ms (mediana de 6) |
| Abertura a frio até a lista, API com 1,5 s de latência | 2.382 ms (mediana de 3) |
| Primeiro quadro | 459 ms (mediana de 6) |
| Memória na lista | 170 MB |
| Memória na conversa após rolagem | 330 MB |
| Quadros na rolagem | mediana 14 ms, p90 24 ms, p99 25 ms |

Condições: 4 conversas, uma com 2.007 mensagens, 6 imagens. Em 120 Hz cada quadro tem 8,3 ms. A rolagem é a parte em que o Android só acusou 0,81% de quadros atrasados, então a meta é baixar mediana e p90, não esse percentual.

Referência em `referencia-expo/` (ignorada pelo Git): telas, vídeos, APK de medição e scripts dos dados de teste. Para repetir: `chatfamily/tools/medir.sh` e `chatfamily/tools/resumir.py`.

## Fase 1: núcleo de dados e criptografia (código feito em 27/12/2026)

- [x] Criptografia compatível nos dois sentidos com o app Expo.
- [x] Armazenamento de segredos no Keystore.
- [x] Esquema único do banco, já no formato final, sem as migrações antigas. Coluna com texto normalizado para a busca.
- [x] Repositórios de sessão, conversas, mensagens, reações, membros e chaves.
- [x] Limpeza completa no logout, incluindo `key_share_recipients`.
- [x] Portar os testes de criptografia, estado das conversas, janela de mensagens, respostas, horário, silenciamento e busca.

**Corrige:** conversa sem mensagem que sobe ao topo e troca de ordem a cada abertura; prévia que fica vazia quando a chave chega depois da mensagem; uma conexão por escrita; banco inutilizado até reiniciar se a primeira abertura falhar; mídia de conversa excluída que fica no aparelho; texto mantido após exclusão remota.

**Pronto quando:** os testes passam e os vetores do TypeScript são decifrados pelo Kotlin, e vice-versa.

### Como ficou

- `core/` tem criptografia, banco, segredos, mídia e horários. `data/` tem os repositórios, ligados em `DataLayer`. A interface ainda não usa nada disso; entra nas fases 3 e 4.
- Segredos: arquivo próprio, separado do banco, cifrado por uma chave de dados que o Keystore protege. Falha temporária do Keystore gera erro, sem apagar nada. Se a chave do Keystore for perdida, os segredos são descartados e o aparelho precisa de nova aprovação ou restauração do backup.
- A prévia da conversa é recalculada na mesma transação que grava a mensagem. Ela guarda o texto cifrado, para ser decifrada quando a chave chegar, e é casada pelo IV, porque a API grava `last_message_at` só com segundos.
- A busca lê o banco linha a linha e guarda só os 50 melhores, sem índice em memória.
- Testes em `src/sharedTest` rodam no PC, com o SQLite 3.18 do Android 8, e no aparelho (`./gradlew :app:connectedDebugAndroidTest`). A versão debug usa `com.archieapps.chatapp.debug` e não toca no app de verdade.

**Também corrigido:** exclusão remota ignorada quando havia edição pendente; mensagem excluída que voltava com dados antigos; texto original de edição guardado depois de confirmada; destaque deslocado na busca com caracteres decompostos.

**No Galaxy A55:** 45 testes passam no aparelho, com SQLite e Keystore reais. Derivar a senha de backup leva 0,51 s (a implementação pronta do Android leva 0,88 s).

Ficaram para as fases que usam: exportação, tamanho de mídia formatado, grupos em comum e nome da conversa (7); travas de envio (3); imagens do visualizador (6).

## Fase 2: API sem Expo

- [x] Substituir `ExpoPush` por envio FCM HTTP v1 com conta de serviço, mensagens só de dados e prioridade alta.
- [x] Trocar `EXPO_ACCESS_TOKEN` pela configuração do Firebase em `config.rs`, `state.rs`, `.env.example`, `README.md` e testes.
- [x] Remover tokens inválidos do banco quando o FCM os recusar; migração para limpar tokens `ExponentPushToken`.
- [x] Respeitar o limite de 4 KB do FCM; acima disso, enviar sem texto cifrado.
- [x] Notificar áudio e imagem só depois do upload, sem duplicar em reenvio.
- [x] `DELETE` de criança com opção de apagar as conversas, em uma única transação.
- [x] WebSocket só com token no cabeçalho `Authorization`, fora da URL.
- [x] Corrigir o deadlock ao criar mensagens simultâneas no mesmo grupo, que devolve erro 500: travar a conversa antes do `INSERT` e repetir em caso de deadlock.
- [x] Testes para cada item, incluindo envio simultâneo.

Concluída em 27/12/2026, sem commit. 54 testes passam. Pushes reais (texto, texto longo e áudio) chegaram ao A55 por um app receptor temporário, já removido.

- Firebase: projeto `chat-85983`, que já tinha o app `com.archieapps.chatapp`. Conta de serviço em `~/.config/chat-family/firebase-service-account.json` e `google-services.json` em `chatfamily/app/`, ambos fora do Git. No servidor, copiar a conta de serviço e definir `FIREBASE_SERVICE_ACCOUNT`.
- Dados do push: `chatId`, `tenantId`, `messageId`, `senderId`, `type` e, em texto que caiba, `ciphertext` e `iv`.
- Excluir criança: `DELETE /members/{id}?delete_chats=true` apaga todas as conversas diretas dela, inclusive com outros membros, e os arquivos em disco. Grupos ficam.
- WebSocket: só `Authorization: Bearer`. O app Expo atual não recebe mais tempo real com esta API.
- Prévia da conversa: `last_message_at` agora é igual ao `created_at` da mensagem, com microssegundos.
- Para as telas de referência que faltam, usar a API antiga em `referencia-expo/ferramentas/api-antiga`, com um banco próprio.

**Pronto quando:** `cargo test` passa, não resta Expo na API e um push de teste chega ao celular.

## Fase 3: rede, sessão e sincronização (feita em 27/12/2026)

- [x] Cliente HTTP com timeout, renovação única de token e logout só quando o servidor recusar.
- [x] Sessão local exibida na hora; `/auth/me` valida em segundo plano.
- [x] Tempo real ligado à conectividade, com ping de 20 s, reconexão progressiva e cursor salvo só depois de aplicar o evento.
- [x] Sincronização por conversa com progresso salvo a cada página e no máximo 3 conversas simultâneas.
- [x] Download de mídia com no máximo 4 simultâneos e gravação em lote.
- [x] Fila única de envio para texto, áudio, imagem, edição, exclusão e reação.
- [x] Distribuição de chaves que ignora aparelho com chave inválida e continua para os demais.

**Corrige:** abertura presa à rede; tempo real desligado após abrir offline; foto dada como enviada antes do upload; sessão revogada que reabre como offline; envio bloqueado por um aparelho; repetição sem limite das confirmações de leitura.

**Pronto quando:** testes com servidor falso cobrem queda no meio do upload, sessão revogada, abertura offline com retorno da rede e aparelho com chave inválida.

### Como ficou

Concluída sem commit. No PC passam 91 testes, um deles com a API real (`LiveApiTest`, ligado pela variável `CHAT_API_URL`). No A55 passam 77. O release com R8 abre no aparelho e tem 1.113.984 bytes (fase 1: 835.360).

- `AppContainer` liga tudo e `ChatApplication` o inicia. A interface ainda não usa nada disso; entra na fase 4.
- A fila de envio tem duas vias: uma para texto, edição, exclusão, reação e leitura, outra para mídia. Assim uma foto lenta não segura as mensagens de texto.
- Uma foto só vira enviada depois do upload. Falha de rede ou do servidor repete de 2 s a 5 min. Envio recusado só volta a ser tentado após reconexão, chave nova, mudança de silêncio ou pedido do usuário.
- A lista de conversas é buscada a cada reconexão, porque a API não manda eventos de conversa da qual a pessoa saiu.
- Um evento que falha 5 vezes seguidas por erro do servidor é pulado, para não travar os seguintes.
- O id e a chave do aparelho nascem e morrem juntos, porque a API não aceita trocar a chave.
- A mídia é baixada só do servidor da API, para o token nunca ir a outro endereço.

**Também corrigido:** edição feita durante o envio que se perdia; uma recusa ao buscar chaves apagava a conversa local (erro do código novo, achado nos testes).

**Risco conhecido:** se a resposta da renovação do token se perder depois de o servidor já ter trocado, a sessão é recusada e a pessoa precisa entrar de novo. Só se resolve na API, aceitando o token anterior por alguns segundos.

**Falta conferir:** login e sincronização no release com R8, contra a API. Hoje ele só foi aberto, sem sessão; fazer na fase 4, quando houver tela de login.

Ficaram para as fases que usam: copiar chaves novas para o backup com senha (4); ações de administração (7); envio do token de push (8).

## Fase 4: tema, componentes, acesso e lista

- [x] Tokens, tipografia com as mesmas alturas de linha e limites de escala de fonte.
- [x] Ícones usados do Ionicons e MaterialIcons convertidos em vetores.
- [x] Alerta, toast, menu, cabeçalho, avatar, bolinhas de carregamento e vibrações.
- [x] Login, cadastro, convite, código da criança e espera por aprovação.
- [x] Restauração de backup e tela de criptografia.
- [x] Lista de conversas, busca global, puxar para atualizar e perfil com troca de tema.

**Corrige:** erro do código da criança que some; formulário de senha apagado ao errar; aviso só com "OK" que não fecha com voltar; espera infinita em perfil inexistente; clarão do tema errado ao abrir.

**Pronto quando:** as telas batem com as capturas do Expo em claro, escuro e fonte ampliada.

### Como ficou

Concluída sem commit. No PC passam 100 testes, incluindo o de ponta a ponta com a API real; no A55 passam 81. O lint não tem erros. O release com R8 fez login, restauração, busca e criptografia contra a API local. O APK tem 1.738.305 bytes (fase 3: 1.113.984) e abriu a frio entre 212 e 305 ms com sessão ativa.

- Capturas comparadas com o Expo no A55: login, convite, código da criança, espera, restauração, lista, busca, perfil, alerta e criptografia, com desvio de 1 a 2 px. O que não foi comparado em cada tema ou na fonte de 150% usa os mesmos componentes.
- O React Native arredonda a letra para cima em pixels, não segue a curva de fonte do Android 14 na entrelinha e aplica a opacidade elemento a elemento. O app novo faz o mesmo (`Type.kt` e `Basics.kt`).
- Os ícones são gerados das fontes originais por `chatfamily/tools/icones.py`. Os que só aparecem nas fases 5 a 7 já estão prontos, e o release descarta os não usados.
- Chaves novas entram no backup enquanto ele está desbloqueado. Se a troca de senha falhar no meio, as cópias voltam para a senha antiga.
- A restauração só é oferecida quando há backup de uma conversa sem chave no aparelho. No Expo ela reaparecia a cada abertura.
- Conversa e Gerenciamento são telas provisórias até as fases 5 e 7. A provisória do Gerenciamento só leva à criptografia.

**Diferenças de propósito:** a senha digitada continua no campo depois de um erro; voltar no cadastro e no convite leva ao login; a tela de criptografia não mostra porcentagem ao derivar a chave, porque leva cerca de meio segundo.

**Falta conferir:** a escolha da foto de perfil pela galeria (o corte e o envio foram testados separados), as animações lado a lado em vídeo, e o menu e a vibração, que só têm uso a partir da fase 5.

## Fase 5: conversa

- [x] Lista invertida com chaves estáveis, 50 mensagens por página e posição mantida ao carregar antigas.
- [x] Bolhas, citações, separador de dia, etiqueta flutuante, confirmações de leitura e reações.
- [x] Deslizar para responder: limite de 56, ativa em 48.
- [x] Menu ao segurar por 400 ms, com as mesmas animações.
- [x] Campo de texto acompanhando o teclado, edição, resposta e anexos.
- [x] Ir até a mensagem, com destaque de 1,6 s.
- [x] Silenciamento da criança e modo somente leitura.

**Corrige:** voltar com o menu de reações aberto sai da conversa; todas as bolhas redesenhadas à toa; edição recusada que perde o texto; "Hoje" e "Ontem" errados após a meia-noite; citação indisponível sem aviso; opções de editar e apagar visíveis após 1 hora.

**Pronto quando:** uma conversa com 5 mil mensagens rola lisa no A55 e receber uma mensagem redesenha só o necessário.

### Como ficou

Concluída sem commit. No PC passam 110 testes, um deles com a API real; no A55 passam 82. O lint não tem erros. O APK tem cerca de 1,86 MB (fase 4: 1.738.305 bytes).

| Medida no A55, conversa com 5 mil mensagens | Expo (2.007 mensagens) | Kotlin |
|---|---|---|
| Quadros na rolagem, mediana | 14 ms | 8 ms |
| Quadros na rolagem, p90 | 24 ms | 12 ms |
| Quadros atrasados | 0,81% | 0,22% |

- Medido com o release e o perfil de compilação aplicado, que o Android gera sozinho com o uso.
- Receber uma mensagem redesenha uma bolha; com a lista rolada para cima, nenhuma; digitar, nenhuma.
- A sombra das bolhas é uma imagem gerada uma vez e carimbada (`BubbleShadow.kt`). A sombra do sistema custava 6 ms por quadro, porque a bolha tem um canto diferente dos outros.
- As regras de cada linha ficam em `ConversationRows.kt`, sem depender da tela. O que muda com o tempo (meia-noite, 1 hora para editar, fim do silêncio) é recalculado na hora certa.
- A folha de silêncio (`ui/mute`) já serve para o Gerenciamento da fase 7.
- Provisórios que só avisam "Disponível em breve": câmera, galeria, microfone, tocar áudio, abrir foto (fase 6) e exportar (fase 7). Dados, Pesquisar e Mídias abrem uma tela provisória (fase 7).

**Diferenças de propósito:** mensagem nova não move a lista de quem está lendo as antigas; o destaque de 1,6 s conta a partir da chegada à mensagem; o texto que estava no campo volta ao terminar uma edição; o aviso "Mensagem copiada" não aparece do Android 13 em diante, porque o sistema já mostra o dele; a conversa fecha sozinha se a pessoa for removida dela.

**Falta conferir:** animações lado a lado em vídeo; bolha de foto em envio e com falha, que só dá para gerar com o envio da fase 6; a virada da meia-noite e o fim da hora de edição foram testados só nas regras, não esperando no aparelho.

## Fase 6: mídia

- [x] Gravação segurando o botão: mínimo de 1 s, sem perder o toque durante a permissão.
- [x] Reprodução com um só player, velocidades 1x, 1,5x e 2x, arraste e sequência automática.
- [x] Imagem limitada a 1600 px e qualidade 82, prévia e envio.
- [x] Visualizador com zoom de até 5x, toque duplo em 2,5x e troca por arraste.
- [x] Editor de recorte com rotação, espelhamento e proporções, usando os testes de `imageEdit`. Usar também na foto de perfil: o Expo deixa escolher o corte quadrado, e a fase 4 corta pelo centro.
- [x] Salvar no álbum ChatFamily, compartilhar, copiar e encaminhar.

**Corrige:** um player por bolha; fotos decodificadas em tamanho cheio; "Resposta enviada" exibida mesmo com falha.

**Pronto quando:** gestos e recortes conferem lado a lado com o Expo e a memória fica estável após abrir 50 fotos.

### Como ficou

Concluída sem commit. No PC passam 128 testes, um deles com a API real; no A55 passam 90. O lint não tem erros. O APK tem 1.912.909 bytes (fase 5: 1.856.317). Nenhuma biblioteca nova: gravação, reprodução e recorte usam o que o Android já tem.

| Medida no A55, com fotos de 1600 px | Valor |
|---|---|
| Memória ao abrir o visualizador (depuração) | 201 MB |
| Memória ao longo de 48 fotos seguidas (depuração) | 196 a 212 MB |
| Memória ao voltar para a conversa (depuração) | 181 MB |
| Quadros ao trocar de foto (release), mediana e p90 | 5 ms e 7 ms |
| Quadros atrasados (release) | 1 em 428 |

- `ui/voice`: um só player por conversa (`VoicePlayer`), gravação (`VoiceCapture` e `VoiceRecorder`) e a bolha de áudio.
- `ui/photo`: prévia, editor de recorte, paginador com zoom, visualizador e encaminhar.
- `core/media`: contas do recorte (`ImageEdit.kt`, com os testes de `imageEdit` portados), processamento da imagem e álbum ChatFamily.
- A prévia desenha o recorte na hora, sem gerar arquivo. A imagem só é processada uma vez, no envio, e lida no tamanho necessário.
- A foto de perfil usa o mesmo editor, travado em 1:1.
- Provisório que só avisa "Disponível em breve": exportar (fase 7).

**Defeitos encontrados e corrigidos na conferência:** o visualizador podia abrir na foto mais antiga quando a tocada tinha acabado de chegar; uma busca lenta de reações podia gravar por cima de uma mais nova (vinha da fase 3).

**Diferenças de propósito:**

- O visualizador percorre todas as fotos da conversa, não só as já carregadas na tela.
- Foto recebida vai para o álbum quando chega, mesmo com a conversa fechada. O histórico baixado no primeiro acesso não vai; no Expo ia o que aparecesse ao abrir a conversa.
- Salvar de novo a mesma foto não cria cópia no álbum.
- Depois de conceder o microfone, um aviso pede para segurar o botão de novo; a gravação nunca começa sem o dedo na tela.
- "Resposta enviada" e "Imagem encaminhada" só aparecem quando o servidor confirma. Sem conexão, o aviso diz que será enviada depois.
- "Imagem copiada" não aparece do Android 13 em diante, porque o sistema já mostra o dele.

**Falta conferir:** tirar uma foto de verdade pela câmera (só abri e cancelei); o Expo lado a lado, porque ele não está instalado e só o visualizador tem captura de referência (gravação, recorte e encaminhar seguiram as medidas do código); aparelhos com Android 8 e 9, em que salvar na galeria pede permissão; criança silenciada no visualizador.

## Fase 7: informações e administração

- [x] Informações da conversa: membros, grupos em comum, mídias, busca, armazenamento, exportar e limpar.
- [x] Grade de mídias virtualizada, com miniaturas no tamanho certo.
- [x] Busca filtrada no banco e pontuada fora da thread principal, com os mesmos resultados.
- [x] Exportação gravada aos poucos.
- [x] Administração: participantes, aparelhos pendentes, grupos, fotos e silenciamento.

**Corrige:** painel que pisca quando a rede oscila; aviso de "nada encontrado" antes do resultado; exclusão parcial da criança (com a fase 2).

**Pronto quando:** todas as ações de adulto e de criança funcionam contra a API local.

### Como ficou

Concluída sem commit. No PC passam 140 testes, um deles com a API real; no A55 passam 93; na API passam 54. O lint não tem erros. O APK tem 2.004.173 bytes (fase 6: 1.912.909). Nenhuma biblioteca nova.

- **Grade de mídias no A55 (release, 48 fotos ou mais):** 503 quadros, 3 atrasados (0,6%). O "Mostrar mais" do Expo saiu, porque a grade só monta o que aparece.
- **Exportação:** cada mensagem vai do banco direto para o arquivo. Conferida com 5.075 mensagens, uma linha por mensagem.
- **Chaves ao aprovar:** o Expo enviava a chave antes de aprovar, e a API sempre recusava. Agora aprova primeiro e entrega a chave de cada conversa em seguida, sem esperar uma mensagem nova.

**Defeitos corrigidos além dos previstos:**

- API: aparelho recusado continuava na lista de pendentes; agora sai e só volta com um novo login.
- Grupo com criança já apagada não podia ser editado, porque a API recusava o participante excluído.
- Botão de copiar o código ficava por baixo da etiqueta "Criança".
- Mensagens de erro do servidor apareciam em inglês nos formulários.

**Sem rede:** um formulário aberto continua aberto, com o que foi digitado. Os botões de criar, editar e apagar da tela seguem sumindo, como no Expo. Isso foi testado com a API parada, não com o Wi-Fi desligado, porque a depuração do celular passa por ele.

**Diferença visual proposital:** a etiqueta "Criança" subiu para a linha do nome, para não cobrir o código.

## Fase 8: notificações

- [x] Serviço FCM que decifra no aparelho e mostra remetente e trecho de até 120 caracteres.
- [x] Canal "Mensagens" com importância alta e sem aviso com o app aberto.
- [x] Toque abre a conversa na mensagem, inclusive com o app fechado.
- [x] Permissão de notificação e envio do token após login e renovação.

**Corrige:** push que não funciona hoje.

**Pronto quando:** chegam texto, áudio e imagem com o app aberto, em segundo plano, removido dos recentes e com a tela bloqueada.

Depende da fase 2 e dos arquivos do Firebase.

### Como ficou

Concluída em 27/12/2026, sem commit. No PC passam 147 testes, um deles com a API real. No A55 todos passaram, mas o de troca de senha estourou os 20 s uma vez com o aparelho quente; repetido, passou 3 de 3, em 15 s. O lint não tem erros. O APK tem 2.310.758 bytes (fase 7: 2.004.173); a diferença é a biblioteca do Firebase, `firebase-messaging` 26.0.3.

- **Firebase:** sem o plugin `google-services`. O `app/build.gradle.kts` lê o `google-services.json` e gera os recursos; sem o arquivo o app compila, só não recebe push.
- **Token:** enviado depois do login aprovado e só quando muda, porque cada envio avisa os outros aparelhos. O Expo mandava de novo a cada abertura.
- **Texto que não coube no push:** o app busca a mensagem na API. Sem resposta em 8 segundos, mostra "Nova mensagem".
- **Conversa sem chave no aparelho:** a chave é buscada antes de decifrar.
- **Permissão:** pedida ao chegar à lista de conversas, a partir do Android 13.
- **Canal:** mantém o identificador `messages-v2` do Expo.

- **No A55, com FCM real:** nada aparece com o app aberto. Texto, texto longo, foto e áudio chegaram em até 2 s, contando segundo plano, removido dos recentes, tela apagada e repouso profundo. O release foi conferido com texto.
- **Não automatizado:** o toque do dedo na cortina. O destino foi testado disparando a mesma intent da notificação.

**Defeitos corrigidos além dos previstos:**

- Sair da conta apaga as notificações, e push de outra família ou com a conta fora é ignorado.
- O corte em 120 caracteres não parte mais um emoji ao meio.
- Tocar com a conversa já aberta volta para ela, em vez de empilhar outra igual.

## Fase 9: desempenho, paridade e entrega

- [x] Baseline Profile de abertura e rolagem.
- [x] Repetir as medições da fase 0 e preencher a tabela de antes e depois.
- [x] Revisar o APK e remover o que não for usado.
- [x] Comparar todas as telas com o Expo e percorrer o app como adulto e como criança, online e offline.
- [ ] Você aprovar a paridade.
- [ ] Remover o Expo do repositório: `app/`, `components/`, `hooks/`, `lib/`, `src/`, `context/`, `theme/`, `types/`, `__tests__/`, `android/`, `assets/`, `referencia-expo/`, arquivos de npm, Expo, Jest, ESLint e TypeScript. Listar o que será apagado antes.
- [ ] Atualizar `README.md` e `.gitignore`.
- [ ] Subir `versionCode` e `versionName`, gerar o release e publicar pelo `publish.sh` do Sideload.

**Pronto quando:** o app Kotlin está no Sideload e o repositório não tem mais Expo.

### Antes e depois (A55, 27/12/2026)

Os dois medidos na mesma noite, recém-instalados (sem perfil de compilação), com os mesmos dados: 4 conversas, uma com mais de 5 mil mensagens. A abertura parte da tela de data e hora do sistema.

| Medida | Expo | Kotlin | Kotlin com perfil | Meta |
|---|---|---|---|---|
| Abertura a frio até a lista | 902 ms | 330 ms | 331 ms | 430 ms |
| O mesmo, com 1,5 s de latência na API | 2.480 ms | não medido | 330 ms | 430 ms |
| Primeiro quadro | 515 ms | 252 ms | 198 ms | - |
| Memória na lista | 173 MB | 61 MB | 69 MB | 120 MB |
| Memória na conversa após rolagem | 348 MB | 130 MB | 132 MB | 200 MB |
| Quadros na rolagem, mediana e p90 | 15 e 18 ms | 9 e 13 ms | 8 e 10 ms | 8 e 12 ms |
| APK | 51,6 MB | 2,3 MB | 2,3 MB | 8 MB |

- "Kotlin com perfil" é o Baseline Profile final já compilado pelo Android. A linha com latência na API foi medida com um perfil anterior.
- O perfil não vale na hora da instalação: fora da Play Store, o Android só o compila na manutenção noturna, e cada atualização recomeça o ciclo. Até lá valem os números da coluna "Kotlin": só a rolagem fica 1 ms acima da meta.
- Para regravar o perfil: gerar o release com `-PrecordingProfile`, usar o app por cerca de 1 minuto e rodar `chatfamily/tools/perfil.sh <serial>`.
- APK revisado: 2.305.994 bytes, dos quais cerca de 2 MB são código. Saíram os arquivos `.proto` e `.properties` do Firebase, e o push foi testado de novo no release depois disso.
- Defeito do Expo visto na medição: com senha de criptografia, ele pede a senha a cada abertura. O Kotlin não pede.

### Entrega (27/12/2026)

- API nova publicada em `https://family.isarchie.com.br` (commit `6ae2862`).
- App 2.0.1 (3) enviado ao Sideload, aguardando aprovação e teste no celular. O Expo só sai depois disso.
- Cópia dos dois projetos no oracle, em `~/projects/chat-family`, registrada no Orca. Lá a chave vem de `~/keystores`, e todo release gerado em `~/projects` é publicado sozinho no Sideload.

### Paridade (A55, 27/12/2026)

Capturas lado a lado com o Expo, no escuro e no claro: lista, busca, perfil, alerta, conversa, menu, anexo, reações, dados do grupo, gerenciamento e silenciar. Só em um dos temas: acesso, cadastro, convite, código da criança, espera, restauração, visualizador e criptografia. Com fonte de 150%, comparados com o Expo: lista, perfil, alerta e acesso.

Percurso como adulto e como criança, com e sem rede. A mensagem enviada sem rede fica pendente, resiste a fechar o app e sai uma única vez quando a rede volta.

Corrigido nesta passada:

- Restauração: o campo mantinha a senha após uma tentativa. Agora limpa, como no Expo.
- Ao sair da conta, as fotos continuavam na memória. Além de não dever, isso deixava a foto do perfil em branco sem rede logo após entrar de novo.

Diferença proposital: conversa sem mensagens não sobe mais ao topo da lista.

---

## Ordem e dependências

```
0 -> 1 -> 3 -> 4 -> 5 -> 6 -> 7 -> 9
0 -> 2 -----------------------> 8 -> 9
```

A fase 2 pode andar em paralelo à 1. A exclusão da criança na fase 7 e o WebSocket da fase 3 usam o que muda na fase 2.

## Conferência em toda fase

- Testes, lint e build release com R8 passando.
- Tamanho do APK registrado, para notar aumentos cedo.
- Verificação no A55, com comparação visual quando houver tela.
- Cada bug corrigido com um teste que falharia antes, quando for possível testar.

## Riscos

| Risco | Como tratar |
|---|---|
| Criptografia incompatível | Vetores cruzados na fase 1, antes de qualquer tela |
| Zoom, recorte e teclado diferentes do original | Portar a matemática com testes e comparar em vídeo |
| Altura do texto diferente entre React Native e Compose | Fixar as métricas na fase 4, antes das telas |
| R8 remover algo necessário | Testar sempre o release, não só o debug |
| Samsung atrasar notificações | Prioridade alta e teste no A55 com o app em repouso |

## O que falta de você

1. Endereço da API que o app vai usar. O release exige HTTPS. Necessário para testar com a API real; o desenvolvimento segue com a API local.
2. Cofre montado sempre que for gerar um release.
3. Feito em 27/12/2026: `FIREBASE_SERVICE_ACCOUNT` gravada em base64 no `.env` de produção (projeto Chat Family API no painel). Só passa a valer quando a API nova for publicada, porque a versão no ar ignora a variável.
4. Fase 9: aprovar a paridade antes da remoção do Expo.
