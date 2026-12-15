"""Reproducible benchmark suite for CARTUCHO-IA (Experiments 1-5).

Evaluates:
  - Exp 1 & 4: Cross-model portability & AdaptableNeuralReader cost (d=512, 896, 1024)
  - Exp 2: RAG baseline (lexical BM25-only, dense semantic-only) vs CARTUCHO Hybrid
  - Exp 3: SSD-backed tiered memory (2,000 and 10,000 records, float16 vs int8, RSS, p50/p95)
  - Exp 5: Dynamic memory evolution (add, contradiction supersede, delete, compact, integrity)
"""

from __future__ import annotations

import json
import statistics
import tempfile
import time
from pathlib import Path

import numpy as np
import torch
import torch.nn.functional as F

from cartucho import Cartucho, CartuchoReader


def exp1_and_4_cross_model_reader(root: Path) -> dict:
    cart_dir = root / "exp1_shared.engram"
    embed_dim = 256
    with Cartucho.open(cart_dir, name="shared_exp1", embed_dim=embed_dim) as mem:
        mem.add_many([
            {"content": "El consumo nominal de Kyberos MK-IV es 312 vatios.", "subject": "Kyberos MK-IV", "predicate": "consumo", "object_value": "312 vatios"},
            {"content": "La fuente nominal de Kyberos MK-IV es 48 voltios.", "subject": "Kyberos MK-IV", "predicate": "fuente", "object_value": "48 voltios"},
            {"content": "El codigo secreto de servidor Alpha es 8842-Zeta.", "subject": "servidor Alpha", "predicate": "codigo", "object_value": "8842-Zeta"},
        ])
        hits = mem.search("consumo Kyberos MK-IV", top_k=1)
        m_vec = torch.from_numpy(hits[0].vector).unsqueeze(0).expand(8, embed_dim)

        results = {}
        for name, d_model in [("Pythia-like (d=512)", 512), ("Qwen2.5-0.5B (d=896)", 896), ("Qwen3.5-0.8B (d=1024)", 1024)]:
            torch.manual_seed(42)
            reader = CartuchoReader.load(model=name, mode="neural", d_mem=embed_dim, d_model=d_model, rank=16)
            h_samples = torch.randn(8, d_model)
            target_h = h_samples + F.normalize(torch.randn(8, d_model), dim=-1) * 0.4
            stats = reader.adapt(h_samples, m_vec, target_h, steps=40, lr=3e-2)
            results[name] = {
                "d_model": d_model,
                "cartridge_rebuilds": 0,
                **stats,
            }
        return results


def exp2_rag_vs_cartucho_hybrid(root: Path) -> dict:
    cart_dir = root / "exp2_rag.engram"
    with Cartucho.open(cart_dir, name="exp2", embed_dim=256) as mem:
        distractors = [
            {
                "content": f"Registro operativo {i}: el modulo auxiliar B-{i} mantiene voltaje estable en sector {i % 12}.",
                "subject": f"modulo B-{i}",
                "predicate": "estado",
                "object_value": f"estable-{i}",
            }
            for i in range(500)
        ]
        mem.add_many(distractors)
        mem.add_many([
            {"content": "La unidad Kyberos MK-IV consume 312 vatios.", "subject": "Kyberos MK-IV", "predicate": "consumo nominal", "object_value": "312 vatios"},
            {"content": "El codigo secreto del servidor Alpha es 8842-Zeta.", "subject": "servidor Alpha", "predicate": "codigo secreto", "object_value": "8842-Zeta"},
            {"content": "El Proyecto Helios depende del controlador Astra-9.", "subject": "Proyecto Helios", "predicate": "usa controlador", "object_value": "Astra-9"},
            {"content": "El controlador Astra-9 soporta temperatura limite de 85 C.", "subject": "Astra-9", "predicate": "temperatura limite", "object_value": "85 C"},
            {"content": "La llave maestra del laboratorio Noxium es Violeta-731.", "subject": "laboratorio Noxium", "predicate": "llave maestra", "object_value": "Violeta-731"},
        ])

        queries = [
            ("exact_code", "codigo secreto servidor Alpha", "8842-Zeta"),
            ("paraphrase", "cuantos vatios gasta la unidad kyberos", "312 vatios"),
            ("exact_key", "llave maestra laboratorio Noxium", "Violeta-731"),
            ("multihop", "Proyecto Helios limites termicos", "85 C"),
        ]

        out = {}
        for mode in ("lexical", "semantic", "hybrid"):
            hits_at_3 = 0
            rr_sum = 0.0
            latencies = []
            details = {}
            for qname, qtext, expected in queries:
                t0 = time.perf_counter()
                res = mem.search(qtext, top_k=3, mode=mode)
                latencies.append((time.perf_counter() - t0) * 1000.0)
                rank = 0
                for idx, h in enumerate(res, start=1):
                    if expected.lower() in h.record.content.lower():
                        rank = idx
                        break
                found = rank > 0
                hits_at_3 += int(found)
                rr_sum += (1.0 / rank) if found else 0.0
                details[qname] = found
            lat_sorted = sorted(latencies)
            out[mode] = {
                "recall_at_3": round(hits_at_3 / len(queries), 3),
                "mrr": round(rr_sum / len(queries), 3),
                "p50_ms": round(statistics.median(lat_sorted), 2),
                "p95_ms": round(lat_sorted[-1], 2),
                "details": details,
            }
        return out


def exp3_ssd_scaling(root: Path, n_records: int, slab_dtype: str) -> dict:
    cart_dir = root / f"exp3_{n_records}_{slab_dtype}.engram"
    with Cartucho.open(
        cart_dir,
        name=f"exp3_{slab_dtype}",
        embed_dim=256,
        slab_dtype=slab_dtype,
        max_l1_items=32,
        max_l2_items=128,
    ) as mem:
        t0 = time.perf_counter()
        batch = [
            {
                "content": f"Documento tecnico {i}: parametro P-{i} a {10 + (i % 90)} MHz en nodo R-{i % 50}.",
                "subject": f"nodo R-{i % 50}",
                "predicate": f"parametro P-{i}",
                "object_value": f"{10 + (i % 90)} MHz",
            }
            for i in range(n_records)
        ]
        mem.add_many(batch)
        mem.save()
        ingest_s = time.perf_counter() - t0

        tel = mem.telemetry()
        tel.l1_hits = tel.l2_hits = tel.l3_reads = tel.evictions = tel.bytes_read_from_disk = 0

        rng = np.random.default_rng(7)
        lookup_ms = []
        for _ in range(300):
            rid = int(rng.integers(0, 40)) if rng.random() < 0.75 else int(rng.integers(0, n_records))
            t_q = time.perf_counter()
            assert mem.storage.get_vector(rid) is not None
            lookup_ms.append((time.perf_counter() - t_q) * 1000.0)
        lookup_ms.sort()

        search_ms = []
        for q in ("parametro P-42 nodo R-42", "parametro P-1200", "frecuencia MHz nodo R-5"):
            t_s = time.perf_counter()
            assert mem.search(q, top_k=5)
            search_ms.append((time.perf_counter() - t_s) * 1000.0)

        return {
            "records": n_records,
            "slab_dtype": slab_dtype,
            "ingest_s": round(ingest_s, 3),
            "records_per_sec": round(n_records / max(ingest_s, 1e-6), 1),
            "disk_mb": round(mem.storage.disk_usage_bytes() / (1024 * 1024), 3),
            "rss_mb": round(tel.rss_mb(), 2),
            "cache_hit_rate_pct": round(tel.cache_hit_rate, 2),
            "lookup_p50_ms": round(lookup_ms[len(lookup_ms) // 2], 4),
            "lookup_p95_ms": round(lookup_ms[int(len(lookup_ms) * 0.95)], 4),
            "hybrid_search_avg_ms": round(statistics.mean(search_ms), 2),
        }


def exp5_dynamic_evolution(root: Path) -> dict:
    cart_dir = root / "exp5_dynamic.engram"
    with Cartucho.open(cart_dir, name="exp5", embed_dim=256) as mem:
        ids = {}
        for i in range(40):
            res = mem.add(
                f"El pin de acceso del modulo M-{i} es PIN-{1000 + i}.",
                subject=f"modulo M-{i}",
                predicate="pin de acceso",
                object_value=f"PIN-{1000 + i}",
            )
            ids[i] = res.record.record_id

        t0 = time.perf_counter()
        for i in range(10):
            res = mem.add(
                f"El pin de acceso del modulo M-{i} es NEWPIN-{9000 + i}.",
                subject=f"modulo M-{i}",
                predicate="pin de acceso",
                object_value=f"NEWPIN-{9000 + i}",
            )
            assert res.action == "superseded"
        avg_update_ms = ((time.perf_counter() - t0) * 1000.0) / 10.0

        for i in range(10, 15):
            mem.delete(ids[i], reason="decommissioned")

        updated_ok = sum(
            1 for i in range(10)
            if (hits := mem.search(f"pin de acceso modulo M-{i}", top_k=3))
            and f"NEWPIN-{9000 + i}" in hits[0].record.content
        )
        deleted_leaks = sum(
            1 for i in range(10, 15)
            if any(f"PIN-{1000 + i}" in h.record.content for h in mem.search(f"PIN-{1000 + i}", top_k=3))
        )
        untouched_ok = sum(
            1 for i in range(15, 40)
            if (hits := mem.search(f"pin de acceso modulo M-{i}", top_k=3))
            and f"PIN-{1000 + i}" in hits[0].record.content
        )
        comp = mem.compact()
        integrity = mem.verify_integrity()
        return {
            "updated_accuracy": f"{updated_ok}/10",
            "deleted_leaks": deleted_leaks,
            "untouched_retention": f"{untouched_ok}/25",
            "avg_update_ms": round(avg_update_ms, 2),
            "compaction": comp,
            "integrity_ok": integrity["ok"],
        }


def main() -> None:
    with tempfile.TemporaryDirectory(prefix="cartucho_full_bench_") as tmp:
        root = Path(tmp)
        report = {
            "exp1_exp4_cross_model_reader": exp1_and_4_cross_model_reader(root),
            "exp2_rag_vs_cartucho_hybrid": exp2_rag_vs_cartucho_hybrid(root),
            "exp3_ssd_2k_float16": exp3_ssd_scaling(root, 2000, "float16"),
            "exp3_ssd_2k_int8": exp3_ssd_scaling(root, 2000, "int8"),
            "exp3_ssd_10k_int8": exp3_ssd_scaling(root, 10000, "int8"),
            "exp5_dynamic_evolution": exp5_dynamic_evolution(root),
        }
    print(json.dumps(report, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
