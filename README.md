# btc-usd-widget
Widget Android para cotação de Bitcoin, ações e ETFs (EUA e B3).

## Fontes de dados
| Ativo | Fonte | Reserva |
|---|---|---|
| BTC-USD | CoinGecko | Yahoo Finance, depois Coinbase (só preço) |
| Ações/ETFs (EUA e B3) | Yahoo Finance (sem chave) | nenhuma |

O Yahoo não tem API oficial e pode bloquear temporariamente (HTTP 429). Quando isso acontece o widget
mantém o último preço e mostra o motivo no rodapé; ele volta a atualizar sozinho quando o Yahoo voltar.

## Atualização no intervalo escolhido
O widget usa alarme exato (permitir "Alarmes e lembretes") e, para maior confiabilidade,
desativar a otimização de bateria do app. Ambos os atalhos aparecem em ⚙.
