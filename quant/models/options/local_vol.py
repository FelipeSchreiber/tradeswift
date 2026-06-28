"""Local volatility via formula de Gatheral.

A partir da superficie de variancia total implicita w(k, T) (construida pelos
ajustes SVI por slice e interpolada linearmente em T), a variancia local de
Dupire em coordenadas de log-moneyness e (Gatheral, 'The Volatility Surface',
eq. 1.10):

    v_L = (dw/dT) /
          [ 1 - (k/w) dw/dk
              + (1/4)(-1/4 - 1/w + k^2/w^2)(dw/dk)^2
              + (1/2) d2w/dk2 ]

com k = ln(K / F(T)) e sigma_LV = sqrt(v_L).

O pricer de Monte Carlo simula o log-spot sob a vol local resultante.
"""
from __future__ import annotations

import numpy as np

from . import svi
from .black_scholes import forward


class LocalVolSurface:
    """Superficie de vol local derivada de slices SVI {tenor: SVIParams}."""

    def __init__(self, svi_params: dict, tenor_to_T: dict, spot, rd, rf):
        self.spot = spot
        self.rd = rd
        self.rf = rf
        # ordena por maturidade
        items = sorted(svi_params.items(), key=lambda kv: tenor_to_T[kv[0]])
        self.Ts = np.array([tenor_to_T[t] for t, _ in items])
        self.params = [p for _, p in items]

    # --- variancia total interpolada em T (linear em w, flat fora do range) ---
    def total_variance(self, k, T: float) -> np.ndarray:
        k = np.asarray(k, dtype=float)
        Ts = self.Ts
        if T <= Ts[0]:
            return svi.total_variance(k, self.params[0]) * (T / Ts[0])
        if T >= Ts[-1]:
            return svi.total_variance(k, self.params[-1]) * (T / Ts[-1])
        j = int(np.searchsorted(Ts, T))
        T0, T1 = Ts[j - 1], Ts[j]
        w0 = svi.total_variance(k, self.params[j - 1])
        w1 = svi.total_variance(k, self.params[j])
        a = (T - T0) / (T1 - T0)
        return (1 - a) * w0 + a * w1

    def implied_vol(self, k, T: float) -> np.ndarray:
        return np.sqrt(np.maximum(self.total_variance(k, T), 1e-10) / T)

    # --- variancia local de Gatheral via diferencas finitas ---
    def local_variance(self, k, T: float) -> np.ndarray:
        k = np.asarray(k, dtype=float)
        dk = 1e-3
        dT = max(1e-4, T * 1e-3)

        w = np.maximum(self.total_variance(k, T), 1e-8)
        w_kp = self.total_variance(k + dk, T)
        w_km = self.total_variance(k - dk, T)
        dwdk = (w_kp - w_km) / (2 * dk)
        d2wdk2 = (w_kp - 2 * w + w_km) / (dk**2)

        Tp = T + dT
        Tm = max(T - dT, 1e-6)
        dwdT = (self.total_variance(k, Tp) - self.total_variance(k, Tm)) / (Tp - Tm)

        denom = (
            1.0
            - (k / w) * dwdk
            + 0.25 * (-0.25 - 1.0 / w + (k**2) / (w**2)) * dwdk**2
            + 0.5 * d2wdk2
        )
        denom = np.maximum(denom, 1e-6)
        v_loc = np.maximum(dwdT, 1e-8) / denom
        return np.maximum(v_loc, 1e-8)

    def local_vol(self, k, T: float) -> np.ndarray:
        return np.sqrt(self.local_variance(k, T))

    def local_vol_from_spot(self, S, t: float) -> np.ndarray:
        """Vol local em (S, t): converte spot -> k = ln(S / F(t))."""
        F = forward(self.spot, self.rd, self.rf, max(t, 1e-6))
        k = np.log(np.asarray(S, dtype=float) / F)
        return self.local_vol(k, max(t, 1e-6))

    # --- pricer de Monte Carlo sob vol local ---
    def mc_price(
        self,
        K: float,
        T: float,
        option: str = "call",
        n_paths: int = 40000,
        n_steps: int = 60,
        seed: int = 7,
    ) -> dict:
        rng = np.random.default_rng(seed)
        dt = T / n_steps
        sqrt_dt = np.sqrt(dt)
        drift = (self.rd - self.rf) * dt

        logS = np.full(n_paths, np.log(self.spot))
        for i in range(n_steps):
            t = i * dt
            S = np.exp(logS)
            sig = self.local_vol_from_spot(S, t + dt / 2)
            sig = np.clip(sig, 1e-3, 5.0)
            z = rng.standard_normal(n_paths)
            logS += drift - 0.5 * sig**2 * dt + sig * sqrt_dt * z

        ST = np.exp(logS)
        if option == "call":
            payoff = np.maximum(ST - K, 0.0)
        else:
            payoff = np.maximum(K - ST, 0.0)
        disc = np.exp(-self.rd * T)
        price = disc * payoff.mean()
        stderr = disc * payoff.std(ddof=1) / np.sqrt(n_paths)
        return {"price": float(price), "stderr": float(stderr)}
