"""Local volatility via formula de Gatheral.

A partir da superficie de variancia total implicita w(k, T) (construida pelos
ajustes de smile por slice e interpolada linearmente em T), a variancia local
de Dupire em coordenadas de log-moneyness e (Gatheral, 'The Volatility
Surface', eq. 1.10):

    v_L = (dw/dT) /
          [ 1 - (k/w) dw/dk
              + (1/4)(-1/4 - 1/w + k^2/w^2)(dw/dk)^2
              + (1/2) d2w/dk2 ]

com k = ln(K / F(T)) e sigma_LV = sqrt(v_L).

O pricer simula o log-spot sob a vol local resultante; alem do preco europeu
por Monte Carlo, expoe paths (para visualizacao) e o preco de opcoes
americanas por Longstaff-Schwartz (LSM).
"""
from __future__ import annotations

import numpy as np

from . import svi
from .black_scholes import forward


class LocalVolSurface:
    """Superficie de vol local derivada de funcoes de variancia total por slice.

    Cada slice e descrito por uma funcao w_fn(k) -> variancia total no tenor;
    a interpolacao em T e linear em w (flat-em-vol fora do range, escalando por
    T/T_borda). Construa via os classmethods `from_svi` ou `from_surface`.
    """

    def __init__(self, slice_w_fns, Ts, spot, rd, rf):
        self.spot = spot
        self.rd = rd
        self.rf = rf
        order = np.argsort(np.asarray(Ts, dtype=float))
        self.Ts = np.asarray(Ts, dtype=float)[order]
        self.w_fns = [slice_w_fns[i] for i in order]

    # --- construtores ------------------------------------------------------ #
    @classmethod
    def from_svi(cls, svi_params: dict, tenor_to_T: dict, spot, rd, rf):
        items = sorted(svi_params.items(), key=lambda kv: tenor_to_T[kv[0]])
        Ts = [tenor_to_T[t] for t, _ in items]
        w_fns = [(lambda k, p=p: svi.total_variance(k, p)) for _, p in items]
        return cls(w_fns, Ts, spot, rd, rf)

    @classmethod
    def from_surface(cls, df, method, spot, rd, rf, beta: float = 0.5):
        from .interpolation import build_slice_vol_fns

        Ts, w_fns, _ = build_slice_vol_fns(df, method, beta=beta)
        return cls(w_fns, Ts, spot, rd, rf)

    # --- variancia total interpolada em T ---------------------------------- #
    def total_variance(self, k, T: float) -> np.ndarray:
        k = np.asarray(k, dtype=float)
        Ts = self.Ts
        if T <= Ts[0]:
            return self.w_fns[0](k) * (T / Ts[0])
        if T >= Ts[-1]:
            return self.w_fns[-1](k) * (T / Ts[-1])
        j = int(np.searchsorted(Ts, T))
        T0, T1 = Ts[j - 1], Ts[j]
        w0 = self.w_fns[j - 1](k)
        w1 = self.w_fns[j](k)
        a = (T - T0) / (T1 - T0)
        return (1 - a) * w0 + a * w1

    def implied_vol(self, k, T: float) -> np.ndarray:
        return np.sqrt(np.maximum(self.total_variance(k, T), 1e-10) / T)

    # --- variancia local de Gatheral via diferencas finitas ---------------- #
    def _gatheral_terms(self, k, T: float) -> dict:
        """Termos intermediarios da formula de Gatheral em (k, T).

        Fonte unica da matematica: `local_variance` monta v_loc a partir daqui e
        o endpoint de decomposicao expoe cada componente para debug. Suporta `k`
        escalar ou array (numpy).
        """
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

        term_skew = -(k / w) * dwdk
        term_quartic = 0.25 * (-0.25 - 1.0 / w + (k**2) / (w**2)) * dwdk**2
        term_curv = 0.5 * d2wdk2
        denom = np.maximum(1.0 + term_skew + term_quartic + term_curv, 1e-6)
        v_loc = np.maximum(np.maximum(dwdT, 1e-8) / denom, 1e-8)
        return {
            "w": w, "dwdk": dwdk, "d2wdk2": d2wdk2, "dwdT": dwdT,
            "term_skew": term_skew, "term_quartic": term_quartic,
            "term_curv": term_curv, "denom": denom, "v_loc": v_loc,
        }

    def local_variance(self, k, T: float) -> np.ndarray:
        return self._gatheral_terms(k, T)["v_loc"]

    def local_variance_decomp(self, k: float, T: float) -> dict:
        """Decomposicao escalar da formula de Gatheral em (k, T), pronta p/ JSON."""
        t = self._gatheral_terms(float(k), T)
        w = float(t["w"])
        v_loc = float(t["v_loc"])
        return {
            "k": float(k), "T": float(T),
            "w": w, "implied_vol": float(np.sqrt(max(w, 1e-10) / T)),
            "dwdk": float(t["dwdk"]), "d2wdk2": float(t["d2wdk2"]),
            "dwdT": float(t["dwdT"]),
            "term_skew": float(t["term_skew"]),
            "term_quartic": float(t["term_quartic"]),
            "term_curv": float(t["term_curv"]),
            "denom": float(t["denom"]),
            "v_loc": v_loc, "sigma_lv": float(np.sqrt(v_loc)),
        }

    def local_vol(self, k, T: float) -> np.ndarray:
        return np.sqrt(self.local_variance(k, T))

    def local_vol_from_spot(self, S, t: float) -> np.ndarray:
        """Vol local em (S, t): converte spot -> k = ln(S / F(t))."""
        F = forward(self.spot, self.rd, self.rf, max(t, 1e-6))
        k = np.log(np.asarray(S, dtype=float) / F)
        return self.local_vol(k, max(t, 1e-6))

    # --- nucleo de simulacao do log-spot ----------------------------------- #
    def _simulate_logS(self, T, n_paths, n_steps, seed, keep_full=False):
        """Evolui log(S) sob vol local. Retorna (logS_final, grid?, paths?).

        Se keep_full, devolve a matriz completa (n_steps+1, n_paths) para LSM
        ou visualizacao; caso contrario apenas o estado terminal.
        """
        rng = np.random.default_rng(seed)
        dt = T / n_steps
        sqrt_dt = np.sqrt(dt)
        drift = (self.rd - self.rf) * dt

        logS = np.full(n_paths, np.log(self.spot))
        mat = None
        if keep_full:
            mat = np.empty((n_steps + 1, n_paths))
            mat[0] = logS
        for i in range(n_steps):
            t = i * dt
            S = np.exp(logS)
            sig = np.clip(self.local_vol_from_spot(S, t + dt / 2), 1e-3, 5.0)
            z = rng.standard_normal(n_paths)
            logS = logS + drift - 0.5 * sig**2 * dt + sig * sqrt_dt * z
            if keep_full:
                mat[i + 1] = logS
        grid = np.linspace(0.0, T, n_steps + 1)
        return logS, grid, mat

    # --- pricer europeu por Monte Carlo ------------------------------------ #
    def mc_price(self, K, T, option="call", n_paths=40000, n_steps=60, seed=7):
        logS, _, _ = self._simulate_logS(T, n_paths, n_steps, seed)
        ST = np.exp(logS)
        if option == "call":
            payoff = np.maximum(ST - K, 0.0)
        else:
            payoff = np.maximum(K - ST, 0.0)
        disc = np.exp(-self.rd * T)
        price = disc * payoff.mean()
        stderr = disc * payoff.std(ddof=1) / np.sqrt(n_paths)
        return {"price": float(price), "stderr": float(stderr)}

    # --- saida comum: amostra de paths + densidade terminal ---------------- #
    def _summary(self, logS, grid, mat, n_keep, n_bins, T) -> dict:
        """Monta o dict de saida (paths + densidade de S_T) compartilhado pelos
        tres modelos de simulacao (vol local, GBM e SLV)."""
        paths = np.exp(mat[:, :n_keep]).T  # (n_keep, n_steps+1)
        ST = np.exp(logS)
        counts, edges = np.histogram(ST, bins=n_bins, density=True)
        centers = 0.5 * (edges[:-1] + edges[1:])
        return {
            "t": [float(x) for x in grid],
            "paths": [[float(v) for v in row] for row in paths],
            "ST": {
                "x": [float(c) for c in centers],
                "density": [float(c) for c in counts],
            },
            "mean": float(ST.mean()),
            "std": float(ST.std(ddof=1)),
            "F": float(forward(self.spot, self.rd, self.rf, T)),
        }

    # --- paths + densidade terminal sob vol local (visualizacao) ----------- #
    def mc_paths(self, T, n_paths=20000, n_steps=60, n_keep=80, n_bins=60, seed=7):
        logS, grid, mat = self._simulate_logS(
            T, n_paths, n_steps, seed, keep_full=True
        )
        return self._summary(logS, grid, mat, n_keep, n_bins, T)

    # --- GBM: vol constante (Black-Scholes) -------------------------------- #
    def gbm_paths(self, T, sigma=None, n_paths=20000, n_steps=60, n_keep=80,
                  n_bins=60, seed=7):
        """Monte Carlo sob GBM com vol constante.

        Dinamica risk-neutral dS/S = (rd-rf)dt + sigma dW; o passo em log e exato
        para sigma constante. `sigma=None` usa a vol implicita ATM no prazo T.
        """
        if sigma is None or not np.isfinite(sigma) or sigma <= 0:
            sigma = float(self.implied_vol(0.0, T))
        rng = np.random.default_rng(seed)
        dt = T / n_steps
        sqrt_dt = np.sqrt(dt)
        drift = (self.rd - self.rf) * dt

        logS = np.full(n_paths, np.log(self.spot))
        mat = np.empty((n_steps + 1, n_paths))
        mat[0] = logS
        for i in range(n_steps):
            z = rng.standard_normal(n_paths)
            logS = logS + drift - 0.5 * sigma**2 * dt + sigma * sqrt_dt * z
            mat[i + 1] = logS
        grid = np.linspace(0.0, T, n_steps + 1)
        return self._summary(logS, grid, mat, n_keep, n_bins, T)

    # --- SLV: vol local x variancia estocastica (Heston), leverage desacoplada
    def slv_paths(self, T, v0=None, kappa=2.0, theta=None, xi=0.5, rho=-0.5,
                  n_paths=20000, n_steps=60, n_keep=80, n_bins=60, seed=7):
        """Monte Carlo sob Stochastic Local Volatility (leverage desacoplada).

        Spot:      dS/S = (rd-rf)dt + L(S,t) sqrt(v) dW^S
        Variancia: dv   = kappa(theta - v)dt + xi sqrt(v) dW^v  (Heston/CIR),
                   com d<W^S,W^v> = rho dt.
        Leverage:  L(S,t) = sigma_LV(S,t) / sqrt(E[v_t]),
                   E[v_t] = theta + (v0-theta) e^{-kappa t}  (media fechada do CIR).

        Aproximacao desacoplada: o SLV exato (Gyongy) usaria E[v_t | S_t]; aqui
        usamos E[v_t]. A propriedade de martingale (E[S_T]=F(T)) e preservada.
        v0/theta sao variancias; None -> (vol ATM)^2.
        """
        atm_var = float(self.implied_vol(0.0, T)) ** 2
        if v0 is None or not np.isfinite(v0) or v0 <= 0:
            v0 = atm_var
        if theta is None or not np.isfinite(theta) or theta <= 0:
            theta = atm_var
        rho = float(np.clip(rho, -0.999, 0.999))
        rng = np.random.default_rng(seed)
        dt = T / n_steps
        sqrt_dt = np.sqrt(dt)
        drift = (self.rd - self.rf) * dt

        logS = np.full(n_paths, np.log(self.spot))
        v = np.full(n_paths, float(v0))
        mat = np.empty((n_steps + 1, n_paths))
        mat[0] = logS
        for i in range(n_steps):
            t = i * dt
            Ev = max(theta + (v0 - theta) * np.exp(-kappa * t), 1e-8)
            S = np.exp(logS)
            sig_lv = np.clip(self.local_vol_from_spot(S, t + dt / 2), 1e-3, 5.0)
            lev = np.clip(sig_lv / np.sqrt(Ev), 1e-3, 20.0)
            vpos = np.maximum(v, 0.0)  # full truncation do CIR
            sig = lev * np.sqrt(vpos)  # vol instantanea do spot
            zv = rng.standard_normal(n_paths)
            zperp = rng.standard_normal(n_paths)
            zs = rho * zv + np.sqrt(1.0 - rho**2) * zperp
            logS = logS + drift - 0.5 * sig**2 * dt + sig * sqrt_dt * zs
            v = v + kappa * (theta - vpos) * dt + xi * np.sqrt(vpos) * sqrt_dt * zv
            mat[i + 1] = logS
        grid = np.linspace(0.0, T, n_steps + 1)
        return self._summary(logS, grid, mat, n_keep, n_bins, T)

    # --- pricer americano por Longstaff-Schwartz (LSM) --------------------- #
    def lsm_price(self, K, T, option="put", n_paths=40000, n_steps=60, seed=7):
        _, grid, mat = self._simulate_logS(T, n_paths, n_steps, seed, keep_full=True)
        S = np.exp(mat)  # (n_steps+1, n_paths)
        dt = T / n_steps
        disc_step = np.exp(-self.rd * dt)

        def intrinsic(s):
            return np.maximum(s - K, 0.0) if option == "call" else np.maximum(K - s, 0.0)

        cash = intrinsic(S[-1])  # valor ao carregar ate o vencimento
        for i in range(n_steps - 1, 0, -1):
            cash *= disc_step  # desconta um passo o fluxo futuro
            ex = intrinsic(S[i])
            itm = ex > 0
            if itm.sum() >= 3:
                x = S[i, itm]
                A = np.vstack([np.ones_like(x), x, x**2]).T
                coeff, *_ = np.linalg.lstsq(A, cash[itm], rcond=None)
                cont = A @ coeff
                exercise = ex[itm] >= cont
                idx = np.where(itm)[0][exercise]
                cash[idx] = ex[itm][exercise]
        cash *= disc_step  # ultimo desconto ate t=0
        price = float(cash.mean())
        stderr = float(cash.std(ddof=1) / np.sqrt(n_paths))
        return {"price": price, "stderr": stderr}
