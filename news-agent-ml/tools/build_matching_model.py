"""Builds the packaged matching model from hotchpotch/bekko-embedding-v1-a25m (MIT).

Keeps only the vocabulary needed for English and Bangla, stores the transformer weights as int8, and writes
model.onnx and tokenizer.bin. Usage:
  python build_matching_model.py <onnx/model.onnx> <tokenizer.json> <output dir> [max merge rank]
Needs onnx, onnxruntime and numpy.
"""
import json, os, re, sys
import numpy as np, onnx
from onnx import numpy_helper
from onnxruntime.quantization import QuantType, quantize_dynamic

ALLOWED = re.compile("^[\x20-\x7e\u00a0-\u00ff\u0964\u0965\u0980-\u09ff\u200c\u200d\u2010-\u2015\u2018-\u201f\u2026\u20ac\u20b9\u09f3\u2122\u2212\u2581]+$")
BYTE = re.compile("^<0x[0-9A-F]{2}>$")

def main(source, tokenizer, out, cut):
    model = json.load(open(tokenizer, encoding="utf-8"))["model"]
    vocab, merges = model["vocab"], model["merges"]
    # Dropping only the lowest-priority merges leaves the same tokenizer with a smaller vocabulary.
    def keep(t):
        if t in ("<unk>", "<bos>", "<eos>") or BYTE.match(t): return True
        if not ALLOWED.match(t): return False
        bengali = re.search("[\u0980-\u09ff]", t)
        return len(t) == 1 or bengali or vocab[t] < cut
    kept = sorted((t for t in vocab if keep(t)), key=vocab.get)
    index = {t: i for i, t in enumerate(kept)}
    rules = [(a, b) for a, b in merges if a in index and b in index and a + b in index]
    os.makedirs(out, exist_ok=True)
    # tokenizer.bin, big-endian int32: bos, eos, unk; 256 byte tokens; count, then (code point, id); count, then merges
    # in priority order as (left, right, result). The app needs no token strings.
    unk = index["<unk>"]
    singles = [(ord(t), i) for t, i in index.items() if len(t) == 1]
    data = [index["<bos>"], index["<eos>"], unk] + [index.get(f"<0x{b:02X}>", unk) for b in range(256)]
    data += [len(singles)] + [x for pair in singles for x in pair]
    data += [len(rules)] + [x for l, r in rules for x in (index[l], index[r], index[l + r])]
    np.array(data, dtype=">i4").tofile(os.path.join(out, "tokenizer.bin"))
    if os.environ.get("KEEP_FP32"):
        with open(os.path.join(out, "tokenizer.txt"), "w", encoding="utf-8", newline="\n") as f:
            f.write(f"{len(kept)} {len(rules)}\n" + "".join(t + "\n" for t in kept))
            f.write("".join(f"{index[l]} {index[r]}\n" for l, r in rules))

    graph = onnx.load(source)
    rows = [vocab[t] for t in kept]
    for init in graph.graph.initializer:
        if init.dims and init.dims[0] == len(vocab):
            init.CopyFrom(numpy_helper.from_array(numpy_helper.to_array(init)[rows], init.name))
    pruned = os.path.join(out, "pruned.onnx")
    onnx.save(graph, pruned)
    quantize_dynamic(pruned, os.path.join(out, "model.onnx"), weight_type=QuantType.QInt8, per_channel=True,
                     op_types_to_quantize=["MatMul"])
    if not os.environ.get("KEEP_FP32"): os.remove(pruned)
    print(len(kept), "tokens,", len(rules), "merges,", os.path.getsize(os.path.join(out, "model.onnx")), "bytes")

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4]) if len(sys.argv) > 4 else 120_000)
