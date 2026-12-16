import { describe, expect, it } from 'vitest';
import { computeSplitPreview, formatCents } from './models';

describe('marketplace money helpers', () => {
  it('formats integer cents accurately including negative balances', () => {
    expect(formatCents(0)).toBe('$0.00');
    expect(formatCents(125050)).toBe('$1,250.50');
    expect(formatCents(-405)).toBe('-$4.05');
  });

  it('computes exact integer split preview matching backend basis points', () => {
    const res = computeSplitPreview(10001, 1234);
    expect(res.platformFeeCents).toBe(1234);
    expect(res.sellerNetCents).toBe(8767);
    expect(res.platformFeeCents + res.sellerNetCents).toBe(10001);
  });

  it('returns zeros on invalid preview inputs', () => {
    expect(computeSplitPreview(-100, 1000)).toEqual({ platformFeeCents: 0, sellerNetCents: 0 });
    expect(computeSplitPreview(1000, 6000)).toEqual({ platformFeeCents: 0, sellerNetCents: 0 });
  });
});
