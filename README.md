# btc-usd-widget
Widget Android para cotação de Bitcoin, ações e ETFs (EUA e B3).

## Fontes de dados
| Ativo | Principal | Reserva |
|---|---|---|
| BTC-USD | CoinGecko | Yahoo Finance, depois Coinbase (só preço) |
| Ações/ETFs EUA | Yahoo Finance (sem chave) | Finnhub (chave grátis, opcional) |
| Ações/ETFs B3 (.SA) | Yahoo Finance (sem chave) | brapi.dev (token grátis, opcional) |

As chaves de reserva são opcionais e ficam em ⚙ > "Fontes de reserva". O Yahoo não tem API oficial e pode
bloquear (HTTP 429); quando isso acontece o widget mostra o motivo no rodapé.
A brapi grátis tem atraso de ~30 min e cota mensal baixa, por isso só é usada como reserva.

## Atualização no intervalo escolhido
O widget usa alarme exato (permitir "Alarmes e lembretes") e, para maior confiabilidade,
desativar a otimização de bateria do app. Ambos os atalhos aparecem em ⚙.
