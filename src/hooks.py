from __future__ import annotations

from typing import Iterable, Optional, Union

import torch


class ResidualInjectionHook:
    """Inject a residual delta into the output of a Transformer decoder layer."""

    def __init__(self, model: torch.nn.Module) -> None:
        try:
            layer = model.model.layers[-1]
        except AttributeError as exc:
            raise ValueError("The model does not expose model.model.layers[-1]") from exc

        self.model = model
        self.layer = layer
        self._active = False
        self.delta: Optional[torch.Tensor] = None
        self._handle = layer.register_forward_hook(self._hook)

    def set_delta(self, delta: Optional[torch.Tensor]) -> None:
        if delta is None:
            self.delta = None
            return
        if not isinstance(delta, torch.Tensor):
            raise TypeError("delta must be a torch.Tensor or None")
        self.delta = delta

    def activate(self, delta: torch.Tensor) -> None:
        self.set_delta(delta)
        self._active = True

    def deactivate(self) -> None:
        self._active = False

    def remove(self) -> None:
        self.deactivate()
        self._handle.remove()

    def _inject(self, h_out: torch.Tensor) -> torch.Tensor:
        if self.delta is None:
            return h_out

        delta = self.delta.to(device=h_out.device, dtype=h_out.dtype)

        if h_out.ndim != 3:
            raise ValueError(
                f"Expected hidden states with shape [batch, sequence, hidden], got {tuple(h_out.shape)}"
            )

        if delta.ndim == 1:
            if delta.shape[0] != h_out.shape[-1]:
                raise ValueError(
                    f"delta hidden size {delta.shape[0]} does not match hidden state size {h_out.shape[-1]}"
                )
            h_out = h_out.clone()
            h_out[:, -1, :] = h_out[:, -1, :] + delta
            return h_out

        if delta.ndim == 2:
            if delta.shape[-1] != h_out.shape[-1]:
                raise ValueError(
                    f"delta hidden size {delta.shape[-1]} does not match hidden state size {h_out.shape[-1]}"
                )
            if delta.shape[0] not in (1, h_out.shape[0]):
                raise ValueError(
                    f"delta batch size {delta.shape[0]} is incompatible with hidden state batch {h_out.shape[0]}"
                )
            h_out = h_out.clone()
            h_out[:, -1, :] = h_out[:, -1, :] + delta.to(h_out.dtype)
            return h_out

        if delta.ndim == 3:
            if delta.shape[-1] != h_out.shape[-1]:
                raise ValueError(
                    f"delta hidden size {delta.shape[-1]} does not match hidden state size {h_out.shape[-1]}"
                )

            if delta.shape == h_out.shape:
                return h_out + delta

            if delta.shape[0] in (1, h_out.shape[0]) and delta.shape[1] in (1, h_out.shape[1]):
                h_out = h_out.clone()
                if delta.shape[1] == 1:
                    h_out[:, -1, :] = h_out[:, -1, :] + delta[:, 0, :]
                else:
                    h_out = h_out + delta
                return h_out

        raise ValueError(
            f"Unsupported delta shape {tuple(delta.shape)} for hidden state shape {tuple(h_out.shape)}"
        )

    def _hook(
        self,
        module: torch.nn.Module,
        inputs: tuple,
        output: Union[torch.Tensor, tuple],
    ):
        del module, inputs
        if not self._active or self.delta is None:
            return output

        if isinstance(output, tuple):
            if not output:
                return output
            h_out = output[0]
            if not isinstance(h_out, torch.Tensor):
                return output
            return (self._inject(h_out),) + output[1:]

        if isinstance(output, torch.Tensor):
            return self._inject(output)

        return output


class SyncSSDEngramHook:
    """Synchronously lookup and inject an SSD-backed residual on the last token."""

    def __init__(
        self,
        model: torch.nn.Module,
        store,
        tokenizer,
        alpha: float = 1.0,
    ) -> None:
        try:
            self.layer = model.model.layers[-1]
        except AttributeError as exc:
            raise ValueError("The model does not expose model.model.layers[-1]") from exc

        del tokenizer
        self.store = store
        self.alpha = alpha
        self._active = True
        self._current_ids = []
        self.hits = 0
        self._embedding_hook = model.model.embed_tokens.register_forward_pre_hook(self._embedding_pre_hook)
        self._handle = self.layer.register_forward_hook(self._hook)

    def activate(self) -> None:
        self._active = True

    def deactivate(self) -> None:
        self._active = False

    def reset(self) -> None:
        self._current_ids = []

    def remove(self) -> None:
        self.deactivate()
        self._embedding_hook.remove()
        self._handle.remove()

    def set_alpha(self, alpha: float) -> None:
        self.alpha = float(alpha)

    def _embedding_pre_hook(self, module, args):
        del module
        if not self._active:
            return

        if not args:
            return
        input_ids = args[0]
        if not isinstance(input_ids, torch.Tensor) or input_ids.ndim != 2:
            return

        if input_ids.shape[1] > 1:
            self._current_ids = input_ids[0].detach().cpu().tolist()
        elif input_ids.shape[1] == 1:
            new_id = int(input_ids[0, 0].item())
            self._current_ids.append(new_id)

    def _hook(self, module, inputs, output):
        del module, inputs
        if not self._active:
            return output

        h_out = output[0] if isinstance(output, tuple) else output
        if not isinstance(h_out, torch.Tensor) or h_out.ndim != 3:
            return output

        m_t = self.store.get(self._current_ids)
        if m_t is None:
            return output

        self.hits += 1
        m_t = m_t.to(device=h_out.device, dtype=h_out.dtype)
        h_out = h_out.clone()
        h_out[:, -1, :] = h_out[:, -1, :] + self.alpha * m_t

        if isinstance(output, tuple):
            return (h_out,) + output[1:]
        return h_out


class GatedSSDEngramHook:
    """Cosine-gated synchronous SSD residual injection."""

    def __init__(
        self,
        model: torch.nn.Module,
        store,
        tau: float = 0.88,
        smoothness: float = 20.0,
        alpha: float = 0.5,
        inject_all_positions: bool = False,
    ) -> None:
        try:
            self.layer = model.model.layers[-1]
        except AttributeError as exc:
            raise ValueError("The model does not expose model.model.layers[-1]") from exc

        self.store = store
        self.tau = float(tau)
        self.smoothness = float(smoothness)
        self.alpha = float(alpha)
        self.inject_all_positions = bool(inject_all_positions)
        self._active = True
        self._current_ids = []
        self.hits = 0
        self.similarity_values = []
        self.gate_values = []
        self._embedding_hook = model.model.embed_tokens.register_forward_pre_hook(self._embedding_pre_hook)
        self._handle = self.layer.register_forward_hook(self._hook)

    def activate(self) -> None:
        self._active = True

    def deactivate(self) -> None:
        self._active = False

    def reset(self) -> None:
        self._current_ids = []
        self.hits = 0
        self.similarity_values = []
        self.gate_values = []

    def remove(self) -> None:
        self.deactivate()
        self._embedding_hook.remove()
        self._handle.remove()

    def set_tau(self, tau: float) -> None:
        self.tau = float(tau)

    def _embedding_pre_hook(self, module, args):
        del module
        if not self._active:
            return
        if not args:
            return

        input_ids = args[0]
        if not isinstance(input_ids, torch.Tensor) or input_ids.ndim != 2:
            return

        if input_ids.shape[1] > 1:
            self._current_ids = input_ids[0].detach().cpu().tolist()
        elif input_ids.shape[1] == 1:
            self._current_ids.append(int(input_ids[0, 0].item()))

    def _hook(self, module, inputs, output):
        del module, inputs
        if not self._active:
            return output

        h_out = output[0] if isinstance(output, tuple) else output
        if not isinstance(h_out, torch.Tensor) or h_out.ndim != 3:
            return output

        h_out = h_out.clone()

        if self.inject_all_positions:
            for t in range(h_out.shape[1]):
                prefix_ids = self._current_ids[:t + 1]
                if not prefix_ids:
                    continue
                result = self.store.get_gated(prefix_ids)
                if result is None:
                    continue

                m_t, k_t = result
                h_t = h_out[:, t, :].detach().float()
                k_t = k_t.to(device=h_t.device, dtype=h_t.dtype).flatten()
                sim = torch.nn.functional.cosine_similarity(h_t[0], k_t, dim=0).clamp(-1.0, 1.0)
                g_t = torch.sigmoid(
                    torch.tensor(self.smoothness, device=h_t.device, dtype=h_t.dtype) *
                    (sim - self.tau)
                )
                g_value = float(g_t.item())

                self.hits += 1
                self.similarity_values.append(float(sim.item()))
                self.gate_values.append(g_value)
                m_t = m_t.to(device=h_out.device, dtype=h_out.dtype)
                h_out[:, t, :] = h_out[:, t, :] + g_value * self.alpha * m_t
        else:
            result = self.store.get_gated(self._current_ids)
            if result is None:
                return output

            m_t, k_t = result
            h_t = h_out[:, -1, :].detach().float()
            k_t = k_t.to(device=h_t.device, dtype=h_t.dtype).flatten()
            sim = torch.nn.functional.cosine_similarity(h_t[0], k_t, dim=0).clamp(-1.0, 1.0)
            g_t = torch.sigmoid(
                torch.tensor(self.smoothness, device=h_t.device, dtype=h_t.dtype) *
                (sim - self.tau)
            )
            g_value = float(g_t.item())

            self.hits += 1
            self.similarity_values.append(float(sim.item()))
            self.gate_values.append(g_value)
            m_t = m_t.to(device=h_out.device, dtype=h_out.dtype)
            h_out[:, -1, :] = h_out[:, -1, :] + g_value * self.alpha * m_t

        if isinstance(output, tuple):
            return (h_out,) + output[1:]
        return h_out


class EarlyExitEngramHook:
    """Early-exit Top-K prefetch plus final gated SSD lookup."""

    def __init__(
        self,
        model: torch.nn.Module,
        store,
        r: int = 6,
        top_k: int = 4,
        tau: float = 0.85,
        smoothness: float = 12.0,
        alpha: float = 1.0,
    ) -> None:
        num_layers = len(model.model.layers)
        early_index = num_layers - r
        if early_index < 0:
            raise ValueError("r is larger than the transformer depth")

        self.model = model
        self.store = store
        self.early_layer = model.model.layers[early_index]
        self.final_layer = model.model.layers[-1]
        self.r = r
        self.top_k = top_k
        self.tau = tau
        self.smoothness = smoothness
        self.alpha = alpha
        self._active = True
        self._current_ids = []
        self.hits = 0

        self._embedding_hook = model.model.embed_tokens.register_forward_pre_hook(self._embedding_pre_hook)
        self._early_handle = self.early_layer.register_forward_hook(self._early_hook)
        self._final_handle = self.final_layer.register_forward_hook(self._final_hook)

    def reset(self) -> None:
        self._current_ids = []
        self.hits = 0

    def activate(self) -> None:
        self._active = True

    def deactivate(self) -> None:
        self._active = False

    def remove(self) -> None:
        self.deactivate()
        self._embedding_hook.remove()
        self._early_handle.remove()
        self._final_handle.remove()

    def _embedding_pre_hook(self, module, args):
        del module
        if not self._active:
            return
        if not args:
            return

        input_ids = args[0]
        if not isinstance(input_ids, torch.Tensor) or input_ids.ndim != 2:
            return

        if input_ids.shape[1] > 1:
            self._current_ids = input_ids[0].detach().cpu().tolist()
        elif input_ids.shape[1] == 1:
            self._current_ids.append(int(input_ids[0, 0].item()))

    def _early_hook(self, module, inputs, output):
        del module, inputs
        if not self._active:
            return output

        h_mid = output[0] if isinstance(output, tuple) else output
        if not isinstance(h_mid, torch.Tensor) or h_mid.ndim != 3:
            return output

        self.store.prefetch_async([self._current_ids])

        with torch.no_grad():
            h_last = h_mid[:, -1, :]
            normed = self.model.model.norm(h_last)
            logits = self.model.lm_head(normed)
            candidate_ids = torch.topk(logits, k=min(self.top_k, logits.shape[-1]), dim=-1).indices

        speculative = []
        base = list(self._current_ids)
        for cand_row in candidate_ids.detach().cpu().tolist():
            for cand_id in cand_row:
                speculative.append(base + [int(cand_id)])
        if speculative:
            self.store.prefetch_async(speculative)

        return output

    def _final_hook(self, module, inputs, output):
        del module, inputs
        if not self._active:
            return output

        h_out = output[0] if isinstance(output, tuple) else output
        if not isinstance(h_out, torch.Tensor) or h_out.ndim != 3:
            return output

        result = self.store.get_gated(self._current_ids)
        if result is None:
            return output

        m_t, k_t = result
        h_t = h_out[:, -1, :].detach().float()
        k_t = k_t.to(device=h_t.device, dtype=h_t.dtype).flatten()
        sim = torch.nn.functional.cosine_similarity(h_t[0], k_t, dim=0).clamp(-1.0, 1.0)
        g_t = torch.sigmoid(
            torch.tensor(self.smoothness, device=h_t.device, dtype=h_t.dtype) *
            (sim - self.tau)
        )

        self.hits += 1
        g_value = float(g_t.item())
        m_t = m_t.to(device=h_out.device, dtype=h_out.dtype)
        h_out = h_out.clone()
        h_out[:, -1, :] = h_out[:, -1, :] + g_value * self.alpha * m_t

        if isinstance(output, tuple):
            return (h_out,) + output[1:]
        return h_out
