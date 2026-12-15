"""Comprehensive test suite for CARTUCHO modular architecture (all 5 subsystems + v1 compat)."""

from __future__ import annotations

import threading
from pathlib import Path

import numpy as np
import pytest

from cartucho import (
    AdaptableNeuralReader,
    Cartucho,
    CartuchoReader,
    Provenance,
    detect_engram_version,
)
from src.cartridge import PortableEngramCartridge


def test_developer_api_crud_save_and_integrity(tmp_path: Path) -> None:
    engram_path = tmp_path / "electronics.engram"
    with Cartucho.open(engram_path, name="electronics", embed_dim=128) as memory:
        r1 = memory.add(
            "Un MOSFET es un transistor de efecto de campo controlado por voltaje en la compuerta.",
            subject="MOSFET",
            predicate="definicion",
            object_value="transistor controlado por voltaje",
            provenance=Provenance(source_uri="electronics.md", extractor="unit_test"),
        )
        assert r1.action == "inserted"
        rec_id = r1.record.record_id

        hits = memory.search("¿Cómo funciona un MOSFET?", top_k=3)
        assert hits and "MOSFET" in hits[0].record.content

        up = memory.update(rec_id, "Un MOSFET regula corriente entre drenador y fuente mediante voltaje Vgs.")
        assert up.action == "updated"
        assert up.record.version == 2

        memory.save()
        integrity = memory.verify_integrity()
        assert integrity["ok"] is True
        assert integrity["sha256_match"] is True

        deleted = memory.delete(up.record.record_id)
        assert deleted.action == "deleted"
        assert memory.search("Vgs", top_k=3) == []


def test_batch_ingest_int8_and_vectorized_search(tmp_path: Path) -> None:
    engram_path = tmp_path / "batch_int8.engram"
    with Cartucho.open(engram_path, name="batch_int8", embed_dim=128, slab_dtype="int8") as memory:
        items = [
            {
                "content": f"Registro tecnico {i}: frecuencia {100 + i} Hz en modulo X-{i}.",
                "subject": f"modulo X-{i}",
                "predicate": "frecuencia",
                "object_value": f"{100 + i} Hz",
            }
            for i in range(250)
        ]
        inserted = memory.add_many(items)
        assert len(inserted) == 250
        memory.save()
        assert memory.verify_integrity()["ok"] is True

        hits = memory.search("frecuencia modulo X-142", top_k=3)
        assert hits and "242 Hz" in hits[0].record.content


def test_all_five_readers_over_shared_cartridge(tmp_path: Path) -> None:
    torch = pytest.importorskip("torch")
    engram_path = tmp_path / "readers.engram"
    with Cartucho.open(engram_path, name="readers", embed_dim=128) as memory:
        memory.add(
            "El consumo nominal del Núcleo Kyberos MK-IV es 312 vatios.",
            subject="Nucleo Kyberos MK-IV",
            predicate="consumo nominal",
            object_value="312 vatios",
        )

        # Readers 1, 2, 3 (text, semantic, structured)
        for mode in ("text", "semantic", "structured"):
            reader = CartuchoReader.load(model="generic", mode=mode)
            ctx = memory.retrieve("consumo Kyberos MK-IV", reader=reader)
            assert "312 vatios" in ctx.context
            assert ctx.reader_mode == mode

        # Reader 4: AdaptableNeuralReader (XMemTransfer-inspired) across 3 distinct architectures
        for d_model in (512, 896, 1024):
            neural_reader = CartuchoReader.load(
                model=f"arch_{d_model}", mode="neural", d_mem=128, d_model=d_model, rank=16
            )
            assert isinstance(neural_reader, AdaptableNeuralReader)
            h_t = torch.randn(2, d_model)
            m_t = torch.from_numpy(memory.search("consumo Kyberos MK-IV", top_k=1)[0].vector).unsqueeze(0).expand(2, 128)
            target_h = h_t + 0.25
            stats = neural_reader.adapt(h_t, m_t, target_h, steps=25)
            assert stats["mse_after"] < stats["mse_before"]
            assert stats["mean_gate"] > 0.05

            ctx_neural = memory.retrieve("consumo Kyberos MK-IV", reader=neural_reader, hidden_state=h_t)
            assert ctx_neural.hidden_state.shape == h_t.shape

        # Reader 5: ExperimentalResidualReader (original track)
        res_reader = CartuchoReader.load(mode="residual")
        h_np = np.ones(128, dtype=np.float32)
        ctx_res = memory.retrieve("consumo Kyberos MK-IV", reader=res_reader, hidden_state=h_np, anchor_key=h_np)
        assert ctx_res.hidden_state.shape == (128,)
        assert ctx_res.metadata["gate"] > 0.9


def test_v1_backward_compatibility(tmp_path: Path) -> None:
    v1_dir = tmp_path / "legacy_v1.engram"
    v1 = PortableEngramCartridge(v1_dir, model_id="Qwen/Qwen2.5-0.5B", hidden_size=64, mode="rw")
    v1.put_gated([10, 20, 30, 40], np.ones(64, dtype=np.float32), np.ones(64, dtype=np.float32))
    v1.write_manifest(["manual.md"])
    v1.close()

    assert detect_engram_version(v1_dir) == "1"
    with Cartucho.open(v1_dir, embed_dim=64) as mem:
        assert mem.storage.manifest.v1_legacy_compatible is True
        assert "v1_residual" in mem.storage.manifest.neural_sidecars
        mem.add("Dato nuevo compatible sobre v1.", subject="v1", predicate="estado", object_value="activo")
        assert mem.search("Dato nuevo v1", top_k=2)


def test_evolution_contradiction_compact_and_concurrency(tmp_path: Path) -> None:
    engram_path = tmp_path / "evo.engram"
    with Cartucho.open(engram_path, name="evo", embed_dim=64, max_l1_items=8, max_l2_items=32) as mem:
        r1 = mem.add("PIN Alpha es 1111.", subject="Alpha", predicate="pin", object_value="1111")
        r2 = mem.add("PIN Alpha es 2222.", subject="Alpha", predicate="pin", object_value="2222")
        assert r2.action == "superseded"
        assert r2.superseded_ids == [r1.record.record_id]

        hits = mem.search("PIN Alpha", top_k=5)
        assert len(hits) == 1 and "2222" in hits[0].record.content

        comp = mem.compact()
        assert comp["reclaimed_rows"] == 1
        assert mem.verify_integrity()["ok"] is True

        errors: list[Exception] = []

        def worker() -> None:
            try:
                for _ in range(10):
                    assert mem.search("PIN Alpha", top_k=2)
            except Exception as exc:  # pragma: no cover
                errors.append(exc)

        threads = [threading.Thread(target=worker) for _ in range(4)]
        for th in threads:
            th.start()
        for th in threads:
            th.join()
        assert not errors
