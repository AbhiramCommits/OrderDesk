import type { PositionView } from '../api/types';
import { money, quantity } from '../lib/format';

interface Props {
  positions: PositionView[];
}

export function PositionsPanel({ positions }: Props): JSX.Element {
  const realized = positions.reduce((sum, position) => sum + position.realizedPnl, 0);
  const unrealized = positions.reduce((sum, position) => sum + position.unrealizedPnl, 0);

  return (
    <section className="panel">
      <div className="panel-head">
        <h2>Positions &amp; P&amp;L</h2>
        <span className="muted">
          realized {money(realized)} · unrealized {money(unrealized)}
        </span>
      </div>
      {positions.length === 0 ? (
        <div className="empty">No positions yet.</div>
      ) : (
        <table className="mini-table">
          <thead>
            <tr>
              <th>Account</th>
              <th>Symbol</th>
              <th>Net Qty</th>
              <th>Avg Px</th>
              <th>Realized</th>
              <th>Mark</th>
              <th>Unrealized</th>
            </tr>
          </thead>
          <tbody>
            {positions.map((position) => (
              <tr key={`${position.account}-${position.symbol}`}>
                <td>{position.account}</td>
                <td>{position.symbol}</td>
                <td className={position.netQty >= 0 ? 'buy' : 'sell'}>{quantity(position.netQty)}</td>
                <td>{money(position.avgPx)}</td>
                <td className={position.realizedPnl >= 0 ? 'buy' : 'sell'}>{money(position.realizedPnl)}</td>
                <td>{money(position.markPrice)}</td>
                <td className={position.unrealizedPnl >= 0 ? 'buy' : 'sell'}>
                  {money(position.unrealizedPnl)}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  );
}
