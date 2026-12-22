# Ultron Mobile

Ultron for mobile. Assistente pessoal em Kotlin e Jetpack Compose para Android 13 a 16, com alvo na API 36. O APK inclui as arquiteturas arm64-v8a e x86_64. A tela inicial funciona em modo local, sem cadastro, servidor ou chaves.

## Instalação pelo celular

Para baixar o APK diretamente, abra [a versão publicada](https://github.com/ImperadorLUnar/Ultron-mobile/releases/latest) e toque em **Ultron-Mobile.apk**. Se preferir baixar o artefato de compilação, siga os passos abaixo.

1. Abra [Actions](https://github.com/ImperadorLUnar/Ultron-mobile/actions/workflows/android.yml) no navegador com sua conta GitHub. Se necessário, use a opção de site para computador.
2. Abra uma execução verde e, em **Artifacts**, baixe **Ultron-Mobile**. Extraia o ZIP no app Arquivos. O artefato inclui o APK e o arquivo SHA256SUMS e fica disponível por 14 dias.
3. Abra **Ultron-Mobile.apk**. Se solicitado pelo Android, autorize a instalação para o gerenciador de arquivos de confiança. Revogue a autorização após instalar. Mantenha o Play Protect ligado.
4. Experimente **Ligar a lanterna**, toque em **Enviar** e confirme. A autorização da câmera permite controlar o flash. Para analisar uma foto, abra Visão.

Para solicitar alterações, use o Codex com este repositório selecionado. Cada envio para `main` aciona o [workflow](.github/workflows/android.yml). Para recompilar sem mudar o projeto, use **Run workflow**. O workflow não publica o Worker.

**Assinatura e atualizações.** Sem os segredos de assinatura, cada execução gera uma chave temporária. O Android exige desinstalar a versão anterior para trocar de assinatura e isso apaga os dados locais, incluindo o perfil de voz. Antes de acumular memórias, configure uma chave estável se desejar preservar dados entre compilações. Em **Settings → Secrets and variables → Actions**, guarde o conteúdo em Base64 de um arquivo PKCS12 como `SIGNING_STORE_BASE64` e a senha como `SIGNING_PASSWORD`. Use o alias `ultron` e a mesma senha para a chave e o arquivo. Mantenha uma cópia privada e cifrada. Nunca inclua esses dados em um commit, issue ou mensagem.

## Versão 0.5.0 • comandos com voz cadastrada

1. Em **Ajustes → Cadastrar minha voz**, grave as três frases. Esse perfil verifica o locutor do pedido. Em **Permissões → Chamar em segundo plano**, grave a palavra “Ultron” três vezes e ative a escuta. São cadastros diferentes. Use **Falar** para testar sem a palavra de ativação.
2. Com o aparelho desbloqueado e a voz reconhecida, os pedidos locais para abrir apps, mudar o brilho e o volume e ligar a lanterna seguem direto. Experimente “Pode abrir o YouTube pra mim?”, “Brilho em vinte e cinco por cento” ou “Volume de mídia em quarenta por cento”. O Android ainda exige os acessos de sistema. Pedidos digitados que alteram o aparelho, ações sugeridas pela IA, notificações, localização e envios continuam com revisão. O reconhecimento de locutor pode aceitar gravações ou rejeitar falas curtas.
3. Para abrir apps fora do Ultron, ative **Acessibilidade**. O Android pode impedir a abertura direta. Nesse caso, toque no atalho da notificação, disponível por 45 segundos. Com a tela bloqueada, desbloqueie para revisar o pedido. Na Realme UI, habilite atividade em segundo plano se necessário.
4. Se a pronúncia não for reconhecida, experimente “Abra o mensageiro” ou “Abra o aplicativo vídeos”. Em **Permissões → Apelidos de voz para apps**, digite o nome como foi transcrito, sem o verbo “abrir”, e escolha o destino na lista. Os apelidos são cifrados no aparelho.
5. Peça “Uso da RAM”, “Uso do armazenamento” ou “Clima em Recife”. Os cartões registram dados do instante da consulta. “Clima atual” repete a última cidade consultada com sucesso, mesmo após reiniciar. Informe uma nova cidade para alterá-la. A limpeza de dados de conversa também remove a cidade.

### Câmera e compartilhamento de tela

- Em **Visão → Ver pela câmera**, enquadre o objeto com a câmera traseira e toque em **Usar imagem**. Você também pode dizer “Olhe pela câmera” com o Ultron aberto.
- Em **Visão → Compartilhar tela**, escolha a janela ou a tela no Android e abra o conteúdo desejado. O serviço captura um quadro após seis segundos e encerra o compartilhamento. Volte ao Ultron para revisar. O sistema pode ocultar janelas protegidas, inclusive a do Ultron.
- Confira a prévia, digite uma pergunta opcional e toque em **Enviar ao Gemini** ou **Descartar**. Uma foto em JPEG e a pergunta seguem ao Worker pela rota /v1/vision. A câmera e a tela não transmitem vídeo ao Gemini. A resposta não aciona ferramentas. O aplicativo não grava a imagem no histórico ou na galeria. A prévia expira e a análise depende da chave do Gemini no Worker.
- Ao escolher Fish Audio, os textos de respostas comuns, inclusive métricas do aparelho e clima, são encaminhados para síntese. Perguntas privadas como localização, notificações e análises de imagem usam leitura local. Se a Fish Audio falhar, consulte o texto e a mensagem de erro. A primeira parte das falas longas é curta, e a próxima é solicitada enquanto a anterior toca. A latência depende da rede, da geração e das cotas.

## Central de Acessos do Ultron

Em **Permissões**, escolha os recursos que deseja. O estado é atualizado ao voltar das configurações e enquanto a Central está aberta. **Bloqueado** nos pedidos de execução indica que o Android já recebeu a solicitação e não oferece nova justificativa. Verifique a decisão nas informações do app. Nos acessos especiais o estado fica pendente até o Android liberá-los.

1. Autorize **Microfone** e **Exibir notificações**. Em **Chamar em segundo plano**, grave “Ultron” três vezes, aguarde o cadastro e toque em **Ativar escuta**. Diga a palavra isolada e aguarde o sinal. O APK já contém os modelos. O detector local compara as três amostras por DTW. A transcrição do pedido usa Vosk PT 0.3. Nenhum áudio do microfone vai à nuvem.
2. Em **Bateria sem restrições**, avalie o consumo antes de conceder a exceção. Na Realme UI, procure o Ultron em **Bateria → Gerenciamento de bateria dos apps** e permita atividade em segundo plano. O sistema pode encerrar o processo. A notificação permite pausar, retomar, ditar agora e desligar. Para adicionar o bloco **Escuta Ultron**, edite os atalhos rápidos do Android. Com o serviço desligado, o bloco abre a Central. Após reiniciar, toque no lembrete para reativar a escuta caso estivesse ligada.
3. **Modificar configurações** libera brilho. **Localização** aceita acesso aproximado ou preciso apenas durante o uso. Ao confirmar a consulta, o Android pode usar a rede para identificar o bairro. Se não encontrar o nome, o Ultron exibe as coordenadas. O app não envia a localização ao Worker.
4. **Acessibilidade** e **Ler notificações** são independentes. Se aparecer 'Configuração restrita', vá em Configurações → Apps → Ultron → menu de três pontos (⋮) → Permitir configurações restritas, e depois volte para ativar. Conceda esses acessos somente se confiar na assinatura e precisar dos recursos. Se o sistema não oferecer a opção, respeite o bloqueio.

### Pedidos para experimentar

| Pedido | Comportamento |
| --- | --- |
| Baixa o brilho pra 25%, aumenta o volume da mídia e me diz quanto tenho de bateria e RAM | Com voz verificada, os ajustes seguem direto. Por texto, confira as quatro operações e confirme uma vez. Se alguma falhar, as seguintes param. As já realizadas permanecem. |
| Brilho automático / Coloca mídia em 40% / Aumenta 2 pontos / Volume de alarme em 35% | O Android define os limites e pode vincular toque e notificações ou bloquear o ajuste no modo Não Perturbe. |
| Minha localização / RAM / Bateria / Informações do celular | Consulta local. A localização aparece só na janela privada. |
| Pesquise na web energia solar | Com confirmação, tenta Gemini com Google Search e fontes. Se indisponível, consulta a Wikipédia em português, identificada na resposta. Sem resultado, oferece o navegador. Para manchetes recentes, use o pedido de notícias. |
| Leia a tela do YouTube / Role para baixo no Spotify / Clique em pesquisar no YouTube | Deixe o app de destino atrás do Ultron, faça o pedido e confirme. Volte ao Ultron para conferir o resultado. A leitura mostra um trecho temporário de até 600 caracteres. Para enviar esse trecho ao Gemini, revise e confirme outra vez. |
| Telegram para Ana dizendo Cheguei | Tenta localizar um único contato e preparar um rascunho por acessibilidade. Confira e toque em enviar no próprio aplicativo. |

O serviço de acessibilidade atua somente depois de uma confirmação no Ultron desbloqueado. A lista aceita WhatsApp pessoal, Telegram, Spotify e YouTube. Marque os apps que deseja excluir na Central. As ações dependem dos controles que cada versão do app expõe ao Android. O serviço limita as tentativas a 8 por etapa, com prazo total de 8,5 segundos. Recusa janelas inesperadas, campos de senha e indícios de autenticação ou pagamento. Os filtros são conservadores e podem recusar telas normais. Use os comandos apenas em telas sem dados sensíveis. Cliques se limitam a controles de navegação e reprodução. Não há cliques de compra, pagamento, exclusão ou envio.

### Como funcionam as ações

- A interface WakeWordEngine permite substituir o detector. UltronWakeWordService usa serviço de microfone visível com bloqueio parcial de CPU temporizado e renovado durante a escuta. A captura da palavra pausa durante comandos, respostas e chamadas. O Android pode silenciar o microfone em disputa com outro app. O serviço tenta novamente. O boot apenas oferece uma notificação. Não há sobreposição, SMS direto, assistente padrão, localização em segundo plano, acesso root ou hotword privilegiada.
- ToolRouter resolve os padrões locais primeiro. Com Gemini, outros pedidos de conversa passam pelo Worker em /v1/route com os oito esquemas de ferramentas. O Worker e o Android validam os parâmetros. DeviceActionExecutor registra o tipo e o resultado da ação, sem gravar argumentos no registro. Status, brilho e volume podem ser combinados em até seis operações. As demais ações são individuais. Quando o plano exige confirmação, ela vale por até 90 segundos e exige o botão no aparelho. A ferramenta de mensagens jamais aceita confirmação do modelo.
- A visibilidade de pacotes serve para procurar apps por nome ou apelido e sugerir alternativas. A lista de apps fica no telefone. Para responder pelo WhatsApp, a notificação deve ser única e ter até 15 minutos. Ações de notificação e leitura de tela usam serviços diferentes. Por segurança, confira texto e destino antes de qualquer envio. Evite ditar segredos. Perguntas livres podem ser enviadas ao provedor.
- Para validar no aparelho, teste “Ultron” com o app aberto, em outro app e com a tela apagada. Peça as horas e verifique se a resposta não reativa o microfone. Pause, retome, faça uma chamada e reinicie. Teste brilho e localização antes e depois das permissões. Confira volume, bateria, RAM e apps abertos. Experimente uma busca e uma resposta a uma notificação de teste. Cancele a primeira tentativa e confira o registro antes de confirmar outra.

## Integrações do Android

Abra **Permissões → Configurar acessos**, marque o que deseja e toque em **Continuar**. O Android controla cada grupo. A leitura de notificações exige uma tela especial do sistema e permite acesso a notificações de todos os apps. Revogue acessos no mesmo painel. A internet já está habilitada no manifesto.

Na tela inicial, **Apps** oferece exemplos editáveis. Toque para preencher o campo, ajuste o pedido e envie. Os comandos abaixo também funcionam por voz quando o reconhecimento local entende os termos. Nomes em inglês podem ser difíceis de transcrever. Experimente “mensageiro” para WhatsApp, “música” para Spotify e “vídeos” para YouTube.

| Pedido | Resultado após a confirmação |
| --- | --- |
| Abra o mensageiro | Tenta abrir o WhatsApp pessoal. Para outros apps, use o nome mostrado pelo iniciador. |
| Abra a conversa com Ana no WhatsApp | Abre o número autorizado em **Permissões → WhatsApp**. Use o seletor de telefone ou digite com DDD. Para números internacionais, inclua + e o código do país. Um número explícito pode ser autorizado só para aquela ação. |
| WhatsApp para Ana dizendo Cheguei | Prepara a mensagem na conversa. Revise e toque em enviar no próprio WhatsApp. |
| Responda a Ana dizendo Já saí | Procura uma única notificação do WhatsApp com o título informado e resposta rápida disponível. Confira a prévia e o texto. Confirmar encaminha a resposta imediatamente. Se a notificação mudar ou expirar, repita o comando. A entrega depende do WhatsApp. |
| Pesquise violão no YouTube / Pesquise museus no Google | Usa a pesquisa nativa ou o link oficial. Não exige chaves de terceiros. |
| Toque Imagine no Spotify | Solicita reprodução por nome à sessão de mídia ou ao app. Se nenhum aceitar o pedido, abre a pesquisa para escolher a faixa. A execução depende do Spotify e da conta. |
| Pausar música / Continuar música / Próxima música / Música anterior | Controla uma sessão ativa do Spotify quando o acesso às notificações e a operação estão disponíveis. |
| Evento Dentista amanhã às 14:30 | Com leitura e escrita de calendário, escolha um calendário e confirme para gravar uma hora no fuso do aparelho. Sem esses acessos, salve no editor do Android. Aceita hoje, amanhã ou DD/MM/AAAA. |
| Alarme às sete e meia | Solicita um alarme ao Relógio. Verifique a criação no aplicativo. |
| Resuma as notícias sobre tecnologia | Confirme o tema. Com IA configurada, a opção de resumo envia à IA até três manchetes de até 24 horas com fontes e horários. Os títulos continuam visíveis para conferência. Desmarque para ouvir as manchetes sem resumo. |
| Volume 40% / Status da internet / Informações do celular | Ajusta o volume de mídia ou consulta conexão, modelo, Android, armazenamento e RAM. |
| Configurar internet / Configurar Bluetooth | Abre os controles do sistema para você decidir a mudança. |

Os nomes e números autorizados são cifrados no aparelho e podem ser removidos no painel. O seletor de contatos permite escolher apenas um número. Não é solicitada leitura da lista inteira. Ações reconhecidas de WhatsApp e calendário não vão para a IA. O app não extrai o histórico privado do WhatsApp, não contorna o bloqueio de tela. Em segundo plano, abra o Ultron pela notificação para revisar as ações. O reconhecimento de voz pode errar. Use texto para informações sensíveis.

## Voz e configuração

- **Ajustes → Gemini** envia a pergunta sem diálogo extra. **Incluir histórico** vale para uma pergunta e começa desligado. As ações sensíveis continuam exigindo confirmação. Revise o destino antes de salvar.
- Para a [voz Ultron](https://fish.audio/m/63e836cad21d4731967702e410769c6b), crie uma [chave de API](https://fish.audio/app/api-keys/) e adicione `FISH_API_KEY` como **Secret** no Worker. Mantenha o token atual. Ative **Ouvir respostas em pt-BR** e **Voz Ultron • Fish Audio** e toque em **Salvar ajustes**. Volte a Ajustes e toque em **Testar voz salva**. A voz usa `s3-pro-free`, sujeita a disponibilidade e limites. A resposta vai ao serviço em partes de até 1.000 caracteres. O áudio MP3 é reproduzido em memória. Notificações e localização usam voz local. Cada parte consome uma consulta da cota do Worker.
- **Permissões** permite solicitar microfone, câmera para lanterna e notificações individualmente. A leitura de notificações exige acesso especial nas configurações do sistema. Confira o volume de mídia.
- **Permissões → Gravar Ultron** cadastra três exemplos curtos da palavra isolada. Os padrões acústicos são cifrados no aparelho. Toque em **Ativar escuta** com o app visível. Diga **Ultron**, espere o sinal e fale o pedido. Um serviço de microfone com notificação pode continuar em segundo plano e com a tela apagada. Use **Desligar serviço** para desligar. A escuta consome bateria, pode errar e depende das restrições do fabricante. Após parada forçada, encerramento pelo sistema ou reinício, reative manualmente.
- A chamada usa comparação temporal de características acústicas (DTW). O perfil opcional **Cadastrar minha voz** verifica o locutor do comando após a chamada. Com perfil ativo, use uma frase completa. No segundo plano, o Gemini direto exige perfil, aparelho desbloqueado e configuração válida. Não inclui histórico. Pedidos que exigem revisão ficam em memória por até um minuto enquanto aguardam abertura do app. Toque na notificação, desbloqueie, revise e envie.
- **Clima em Recife** consulta Open-Meteo pela cidade brasileira informada, sem GPS. **Notícias sobre tecnologia** busca no Google Notícias até três manchetes publicadas nas últimas 24 horas, com fonte e horário. **Notícias** busca as manchetes gerais. As consultas enviam cidade ou tema às respectivas fontes. Os resultados dependem da rede e da atualização dos serviços. Uso pessoal, conforme [Open-Meteo](https://open-meteo.com/) e [Google Notícias](https://news.google.com/).
- **Que horas são?**, **Como está a bateria?**, **Espaço livre** e **Acenda a tela** usam APIs locais. Acender a tela depende do suporte do fabricante e mantém o bloqueio. Um aparelho desligado não executa o aplicativo.
- **Ligue para 11999999999** ou **SMS para 11999999999 dizendo cheguei** preparam o discador ou o app de mensagens. Diga os dígitos separadamente. Confira e conclua a ação no outro app. A escolha de um contato não libera a agenda inteira.

## Uso e limites

| Pedido ou controle | O que acontece |
| --- | --- |
| Abra Calculadora | Procura um único app com esse nome no iniciador. Nomes ambíguos exigem outro pedido. |
| Ligue a lanterna / Desligue a lanterna | Usa CameraManager após autorização. Depende do flash estar disponível. |
| Alarme 07:30 | Envia o horário ao app Relógio. Confira e conclua no próprio Relógio. |
| Lembrete em 15 min beber água | Agenda uma notificação por WorkManager. O Android pode atrasá-la. Aceita de 1 minuto a 30 dias. |
| Ler notificações | Abre o acesso especial se faltar autorização. Repita o pedido após conceder. Exibe até oito notificações ativas elegíveis. |
| Memorize prefiro café sem açúcar | Guarda a anotação até a exclusão dos dados. Em **Memórias**, use **Usar no rascunho** para incluir uma nota em uma nova pergunta. |
| Falar | Grava após o toque por até 15 segundos. Uma pausa encerra a captura. O Gemini envia a transcrição diretamente. Ações sensíveis abrem uma revisão. |
| Ajustes → Personalidade | Define o estilo enviado em consultas à IA. Ative a voz local pt-BR ou a voz do Ultron via Fish Audio. |
| Registro | Exibe as últimas 100 ações, cancelamentos e falhas. O registro omite o conteúdo dos pedidos. |

O Ultron transcreve localmente com o Vosk e inclui o modelo de português no APK. Na primeira transcrição, o app extrai cerca de 54 MB de arquivos do modelo para seu armazenamento privado. A voz local depende de um pacote de voz offline pt-BR instalado no Android. O microfone funciona durante gravações e enquanto a escuta opcional estiver ativa.

Em **Ajustes → Cadastrar minha voz**, grave três frases em ambiente silencioso. O WeSpeaker calcula vetores de 256 dimensões localmente. As amostras precisam ser consistentes. A verificação usa similaridade de cosseno com limiar inicial 0,40. Esse valor não foi calibrado para um usuário específico. Quando há cadastro, uma amostra insuficiente ou rejeitada interrompe o pedido de voz. O perfil é opcional e não substitui a autenticação do Android. Há risco de rejeição, imitação e reprodução de gravações. Quem tem acesso ao aparelho desbloqueado ainda pode digitar e alterar ajustes.

O Android pode restringir o acesso a notificações de APKs instalados fora da loja e ocultar conteúdo sensível. O app respeita a decisão do sistema. A lista de notificações é exibida após confirmação. Um pedido de resposta consulta as notificações ativas para montar a prévia local antes de enviar. O texto fica em uma janela temporária. **Ouvir localmente** usa apenas o sintetizador offline. Nunca enviamos as notificações ao Gemini, à Fish Audio ou ao histórico.

## Ativar a IA quando quiser

O backend vem em arquivos. Para usá-lo, configure pelo painel da Cloudflare no navegador do celular.

1. Em **D1**, crie um banco pessoal e execute [schema.sql](worker/schema.sql) no console. A tabela mantém uma linha com o minuto e o total de consultas, sem conversas.
2. Em **Workers & Pages**, crie um Worker em formato de módulo. Copie [index.mjs](worker/index.mjs) para o editor do Worker. Configure um vínculo **D1 database** chamado `DB` apontando para o banco criado.
3. Em **Settings → Variables and Secrets**, configure como segredos `APP_TOKEN` e pelo menos uma das chaves abaixo. Gere um token aleatório exclusivo, por exemplo 64 caracteres hexadecimais em seu gerenciador de senhas. Não use uma chave do provedor como token.
4. Publique o Worker. No Ultron, abra **Ajustes**, informe a origem HTTPS do Worker, sem caminho ou parâmetros, e o mesmo `APP_TOKEN`. Escolha o provedor e salve. Ao mudar a origem o campo do token é limpo.
5. Confira o destino ao salvar. Com Gemini, **Enviar** ou **Falar** inicia a consulta sem confirmação adicional. Uma consulta pode gerar cobrança pelo provedor. Se o token for exposto, substitua-o na Cloudflare e no app.

| Provedor | Segredo no Worker | Modelo padrão | Variável opcional |
| --- | --- | --- | --- |
| NVIDIA | `NVIDIA_API_KEY` | `nvidia/nemotron-3.5-lightning-30b-a3b` | `NVIDIA_MODEL` |
| OpenRouter | `OPENROUTER_API_KEY` | `openai/gpt-4o-mini` | `OPENROUTER_MODEL` |
| Gemini | `GEMINI_API_KEY` | `gemini-3.5-flash-lite` | `GEMINI_MODEL` |

Para usar o Gemini, crie a chave no [Google AI Studio](https://aistudio.google.com/apikey), salve-a como **Secret** em **Variables and Secrets** no seu Worker e escolha **Gemini** nos Ajustes do Ultron. No campo **Token do Worker**, use o valor de `APP_TOKEN`.

O Worker aceita somente POST em `/v1/chat`, `/v1/route`, `/v1/search`  , `/v1/vision` e `/v1/speech` com Bearer token e JSON. A cota é de 12 pedidos por minuto por instalação do Worker. Erros 401 indicam token inválido, 429 indicam cota, 503 indicam falta de chave ou falha do D1 e 502 indicam problema com o provedor. A oferta de modelos pode mudar. Ajuste a variável correspondente se necessário.

## Privacidade e arquitetura

- O [interpretador](app/src/main/java/br/dev/ultron/Commands.kt) classifica exclusivamente o pedido do usuário. [Ferramentas Android](app/src/main/java/br/dev/ultron/AndroidTools.kt) usam APIs do sistema e confirmação. Para ampliar o conjunto de ações, adicione um tipo de comando, o reconhecimento local, a permissão, a confirmação e testes. Respostas da IA nunca são reinterpretadas como comandos.
- A [persistência](app/src/main/java/br/dev/ultron/Store.kt) usa AES-GCM com Android Keystore para o conteúdo das conversas, notas, registros, token, perfil vocal e lembretes. Room mantém tipos e horários em claro. Backup e transferência de dados do app são desativados. Apagar conversas e memórias preserva ajustes, registro, perfil e lembretes já agendados.
- O chat envia ao Worker e ao provedor a pergunta e o estilo de resposta. A opção de contexto inclui até seis mensagens anteriores, inclusive de outro provedor se você tiver alternado. Áudio, perfil vocal, registro e lista de apps permanecem locais. O serviço remoto recebe metadados normais da conexão. Consulte as políticas de retenção dos provedores.
- Os provedores compatíveis com Chat Completions são registrados em `providers` no Worker. Cada entrada fixa destino, segredo e modelo. Para incluir um provedor, adicione a opção correspondente na tela de ajustes e teste o roteamento.

## Verificações automatizadas

O Actions executa os testes do Worker no Node 24, SQL em SQLite e o teste de concorrência com Miniflare e D1 local. A saída HTTP dos provedores é controlada nos testes. O emulador confere os dados de resposta rápida, destinos de pesquisa, pedido de mídia, calendário e cadastro local. A entrega de mensagens e a reprodução com contas reais exigem testes nos aplicativos instalados. O build com JDK 21 baixa e verifica o modelo, roda JUnit, Android Lint, monta a versão release e verifica assinatura e alinhamento de 16 KB. Outro job baixa o artefato, valida a soma, instala o APK no emulador Android 16 e confere se a atividade está em primeiro plano. Os testes de voz reproduzem o caminho de transcrição com uma amostra PCM em português e verificam que silêncio não vira um comando.

Para reproduzir em um ambiente de nuvem com Android SDK 36, Build Tools 35.0.0 e ANDROID_HOME configurado, execute na raiz do checkout.

```bash
node worker/test.mjs
npm ci --prefix worker --ignore-scripts
node worker/runtime.test.mjs
bash fetch-model.sh
bash gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug
bash gradlew --no-daemon assembleRelease assembleReleaseAndroidTest
bash sign-apk.sh
```

As amostras de teste `wake*.pcm` foram sintetizadas com Piper pt-BR Faber, 16 kHz mono. Elas cobrem a palavra, pronúncias próximas e exemplos negativos. Não medem a precisão na voz do proprietário.

Microfone, precisão do reconhecimento, flash, Relógio, notificações, atrasos de bateria e credenciais reais de IA exigem testes no dispositivo e nas contas do proprietário.

## Origem e licenças

A análise do [OpenUltron na revisão 997ff41](https://github.com/codeWithNitish01/OpenUltron/tree/997ff412572217bbee62c4a698f50a8ea821abe8) incluiu `cloud_router.py`, `assistant_tools.py`, `memory/service.py`, `voice_id.py`, LICENSE e NOTICE. Foram aproveitados os conceitos de separação de provedores e de validação de pedidos. A única adaptação de código do projeto é o processamento log-mel de voz, reescrito em Kotlin com FFT própria em [Speaker.kt](app/src/main/java/br/dev/ultron/Speaker.kt). Comandos de desktop, execução de shell, extração automática de fatos e liberação de voz em caso de erro foram excluídos.

[Apache 2.0](app/src/main/assets/OpenUltron-LICENSE.txt) · [Avisos originais](app/src/main/assets/OpenUltron-NOTICE.txt) · [Créditos e modificações](app/src/main/assets/Attribution.txt). Os avisos originais são reproduzidos integralmente e incluem componentes que não fazem parte deste aplicativo. O [modelo WeSpeaker](https://huggingface.co/Wespeaker/wespeaker-voxceleb-resnet34-LM) é usado sem modificações sob [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). O script de compilação verifica o SHA-256 antes de empacotá-lo.
