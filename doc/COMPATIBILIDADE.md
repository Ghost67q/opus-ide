# Compatibilidade do preview (Ambiente virtual)

O preview roda o app dentro da IDE, no mesmo uid, sem
instalar. Este documento diz o que cada recurso entrega
de verdade, o que é simulado e onde está o limite.
Nada aqui finge funcionar: limite declarado é limite.

## Modelo de permissão

Cada recurso (localização, câmera, microfone,
Bluetooth, notificações) tem três eixos independentes,
por projeto, em Configurações de build > Ambiente
virtual > Recursos (e no MCP `sandbox_permissions`):

- **Ativado**: o recurso existe pro app. Desativado =
  permissão negada sem dialog, e desativar limpa o
  consentimento.
- **Simulado / Real**: simulado é contido (dado falso
  ou estado sem hardware, padrão). Real é o aparelho.
- **Consentimento**: ativado não é concedido. Sem
  consentimento, o app pede a permissão e a IDE mostra
  o dialog; permitir grava o consentimento, revogar
  fica na mesma tela.

Modo real só entrega dado real se a IDE realmente tem
a permissão do sistema: a IDE pede ao Android só
quando o recurso real é consentido e usado. Sem a
permissão do sistema pra IDE, o recurso fica contido
e logado, sem vazar e sem crashar por isso. Negação
no preview nunca é permanente e o app virtual nunca
manda o usuário pra tela de configurações do Android:
intent de configurações do guest é contido na sessão,
e pedir de novo volta pro dialog da IDE. Simulado
nunca pede permissão real ao sistema.
Permissão do manifest que é de recurso não duplica na
lista antiga de permissões; as demais seguem como
antes. Mudança vale no próximo launch do preview
(internet é a exceção: aplica ao vivo).

## Recursos

| Recurso | Simulado (consentido) | Real (consentido + IDE com permissão) | Limite |
|---|---|---|---|
| Localização | Posição falsa fixa plausível (gps/network, accuracy, hora atual) em `getLastKnownLocation`, `getCurrentLocation` e `requestLocationUpdates` até `removeUpdates`/parar o preview; providers gps/network/passive ligados | `LocationManager` real do aparelho. Precisa: FINE só com FINE real da IDE; só COARSE real = dado aproximado como o sistema entrega | GNSS/NMEA/geofence/proximidade simulados sem eventos. Desativado/sem consentimento: `SecurityException` como sem permissão |
| Câmera | Lista/características públicas do aparelho (o que app sem CAMERA vê), abertura contida pelo pacote do guest: nunca abre como IDE, sem crash da IDE | `CameraManager` real: abre de verdade (Camera2 e CameraX por baixo) | Sem frame falso Camera2: reproduzir a pilha de câmera pra entregar imagem preta não é viável sem reimplementar o Android, então o simulado não entrega frame. Declarado, sem fake |
| Microfone | Sem gravação simulada | `AudioRecord`/`MediaRecorder` do guest gravam de verdade (mesmo uid, IDE com RECORD_AUDIO) | Gravação direta não passa pelo contexto e não é interceptável sem reproduzir o framework: se a IDE já tem RECORD_AUDIO de outro projeto, guest sem consentimento pode gravar pelo sistema. Sem a permissão real da IDE, o sistema barra. `AudioManager` segue os toggles de som/volume |
| Bluetooth | Adapter desligado, sem pareados, sem descoberta, estado coerente | Estado, pareados e descoberta reais como IDE (BLUETOOTH_CONNECT/SCAN da IDE) | `BluetoothAdapter.getDefaultAdapter()` estático não passa pelo contexto: limite do mesmo uid |
| Notificações | Contidas locais: canais existem, `areNotificationsEnabled` segue o consentimento, nada posta fora | Posta fora do preview como IDE (mesmo uid), com POST_NOTIFICATIONS da IDE | Notificação real sai com a identidade da IDE, não do app |
| Rede | — | Internet ligada: rede real | Internet desligada: socket Java do guest bloqueado e ConnectivityManager/Wifi sem rede; nativo, WebView e DNS são limite (mesmo uid, sem firewall) |

Recebe e emite segue separado: sensores, teclas de
volume, som, vibração, orientação e área de
transferência. Notificações saiu de lá: um controle
só, o recurso.

## Não suportado no preview

Sem toggle fake, não funciona no preview:
acessibilidade, sobreposição de tela, controle de
outros apps, captura global de tela, interação
privilegiada e permissões especiais incompatíveis.
App que depende disso precisa do APK instalado.

## Ciclo de vida

Parar o preview libera o que o simulado registrou
(callbacks de localização simulada e timers). No modo
isolado, a sessão morta mata o processo. No embutido,
câmera/microfone real aberto por guest que não fechou
pode segurar o hardware até fechar: guest fecha o que
abriu, como num app instalado.

## Mesmo uid

O preview é a IDE executando o app: identidade,
permissões do sistema e limites acima são dessa
arquitetura. O que passa fora do contexto (classe
estática/direta, código nativo, WebView) é declarado
por recurso, nunca escondido atrás de um toggle.
