from __future__ import annotations

import json
from pathlib import Path
from typing import Any, Iterable

import torch

from storage import SSDEngramStore


class OfflineExp2Builder:
    def __init__(self, model, tokenizer, store: SSDEngramStore, device: torch.device) -> None:
        self.model = model
        self.tokenizer = tokenizer
        self.store = store
        self.device = device

    def _capture_last_hidden(self, text: str) -> torch.Tensor:
        inputs = self.tokenizer(text, return_tensors="pt")
        input_ids = inputs["input_ids"].to(self.device)
        captured: list[torch.Tensor] = []

        def hook(module, args, output):
            del module, args
            h_out = output[0] if isinstance(output, tuple) else output
            captured.append(h_out[0, -1, :].detach().float().cpu().clone())
            return output

        handle = self.model.model.layers[-1].register_forward_hook(hook)
        try:
            with torch.no_grad():
                self.model(input_ids=input_ids, use_cache=False)
        finally:
            handle.remove()

        if not captured:
            raise RuntimeError("Could not capture final-layer hidden state")
        return captured[-1]

    def _key_for_prefix_and_expected(
        self,
        prefix_text: str,
        expected_text: str,
        prefix_ids: torch.Tensor,
    ) -> torch.Tensor:
        del prefix_text
        expected_ids = self.tokenizer(expected_text, add_special_tokens=False)["input_ids"]
        if not expected_ids:
            raise ValueError("expected text must tokenize to at least one token")
        return prefix_ids

    def build(self, facts: Iterable[dict[str, Any]]) -> int:
        total_rows = 0

        for record in facts:
            fact = record["fact"]
            prompt = record["prompt"]
            expected = record["expected"]

            expected_ids = torch.tensor(
                self.tokenizer(expected, add_special_tokens=False)["input_ids"],
                dtype=torch.long,
            )
            if expected_ids.numel() == 0:
                continue

            for response_index in range(expected_ids.numel()):
                prefix_expected_ids = expected_ids[:response_index]

                if response_index == 0:
                    prefix_generated = ""
                else:
                    prefix_generated = self.tokenizer.decode(prefix_expected_ids, skip_special_tokens=False)

                base_text = f"{prompt}{prefix_generated}"

                context_prefix = "Dato: " + fact + "\n" + prompt
                if prefix_generated:
                    context_prefix += prefix_generated

                h_ctx = self._capture_last_hidden(context_prefix)
                h_base = self._capture_last_hidden(base_text)
                m_t = h_ctx - h_base

                base_ids = self.tokenizer(base_text, add_special_tokens=False)["input_ids"]
                key_ids = base_ids[-self.store.window_size :]

                self.store.put(key_ids, m_t)
                total_rows += 1

        return total_rows

    def build_gated(self, facts: Iterable[dict[str, Any]]) -> int:
        total_rows = 0

        for record in facts:
            fact = record["fact"]
            prompt = record["prompt"]
            expected = record["expected"]

            expected_ids = torch.tensor(
                self.tokenizer(expected, add_special_tokens=False)["input_ids"],
                dtype=torch.long,
            )

            for response_index in range(expected_ids.numel()):
                prefix_expected_ids = expected_ids[:response_index]
                prefix_generated = ""
                if response_index:
                    prefix_generated = self.tokenizer.decode(prefix_expected_ids, skip_special_tokens=False)

                base_text = f"{prompt}{prefix_generated}"
                context_prefix = "Dato: " + fact + "\n" + prompt
                if prefix_generated:
                    context_prefix += prefix_generated

                h_ctx = self._capture_last_hidden(context_prefix)
                h_base = self._capture_last_hidden(base_text)
                m_t = h_ctx - h_base
                k_t = torch.nn.functional.normalize(h_base.float(), p=2, dim=-1)

                base_ids = self.tokenizer(base_text, add_special_tokens=False)["input_ids"]
                key_ids = base_ids[-self.store.window_size :]

                if hasattr(self.store, "put_gated"):
                    self.store.put_gated(key_ids, m_t, k_t)
                else:
                    self.store.put(key_ids, m_t)
                total_rows += 1

        return total_rows
