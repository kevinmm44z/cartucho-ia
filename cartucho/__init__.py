"""CARTUCHO — Universal External Memory Infrastructure for AI."""

from .core import Cartucho, HybridRetrievalEngine
from .evolution import EvolutionResult, MemoryEvolutionEngine
from .format import (
    FORMAT_VERSION,
    CartridgeManifest,
    MemoryRecord,
    PortableSemanticEncoder,
    Provenance,
    Relation,
    canonicalize_text,
    detect_engram_version,
)
from .readers import (
    BaseCartuchoReader,
    CartuchoReader,
    ExperimentalResidualReader,
    MemoryContext,
    RetrievalHit,
    SemanticReader,
    StructuredGraphReader,
    TextRetrievalReader,
)
from .storage import HierarchicalStorageEngine, StorageTelemetry

try:
    from .readers import AdaptableNeuralReader
except ImportError:  # pragma: no cover
    AdaptableNeuralReader = None

__all__ = [
    "FORMAT_VERSION",
    "AdaptableNeuralReader",
    "BaseCartuchoReader",
    "CartridgeManifest",
    "Cartucho",
    "CartuchoReader",
    "EvolutionResult",
    "ExperimentalResidualReader",
    "HierarchicalStorageEngine",
    "HybridRetrievalEngine",
    "MemoryContext",
    "MemoryEvolutionEngine",
    "MemoryRecord",
    "PortableSemanticEncoder",
    "Provenance",
    "Relation",
    "RetrievalHit",
    "SemanticReader",
    "StorageTelemetry",
    "StructuredGraphReader",
    "TextRetrievalReader",
    "canonicalize_text",
    "detect_engram_version",
]
