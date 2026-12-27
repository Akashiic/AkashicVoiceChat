"""Writes src/main/resources/assets/akashicvoicechat/audio/rnnoise.bin from a build of Xiph's RNNoise 0.2 or newer.

Usage: export_weights.py <librnnoise.so> <rnnoise.bin>

The library holds its trained model in the public table `rnnoise_arrays`. The mod keeps the 8 bit weights and, for the
three layers that have none, the 32 bit ones. Layout, little-endian: "RNN2", then for each layer of LAYERS the weights
by column (one column per input), the scale of every output (8 bit layers only), the bias and the diagonal (recurrent
layers only).
"""
import ctypes
import sys

import numpy as np

LAYERS = [('conv1', 195, 128, False), ('conv2', 384, 384, True)]
for number in '123':
    LAYERS += [('gru%s_input' % number, 384, 1152, True), ('gru%s_recurrent' % number, 384, 1152, True)]
LAYERS += [('dense_out', 1536, 32, False), ('vad_dense', 1536, 1, False)]


class WeightArray(ctypes.Structure):
    _fields_ = [('name', ctypes.c_char_p), ('type', ctypes.c_int), ('size', ctypes.c_int), ('data', ctypes.c_void_p)]


def arrays(path):
    result = {}
    for entry in (WeightArray * 100).in_dll(ctypes.CDLL(path), 'rnnoise_arrays'):
        if not entry.name:
            return result
        kind = {0: '<f4', 1: '<i4', 2: 'i1', 3: 'i1'}[entry.type]
        result[entry.name.decode()] = np.frombuffer(ctypes.string_at(entry.data, entry.size), kind)
    raise SystemExit('rnnoise_arrays has no end')


def main(library, target):
    source = arrays(library)
    with open(target, 'wb') as out:
        out.write(b'RNN2')
        for name, inputs, outputs, quantized in LAYERS:
            if quantized:
                index = source.get(name + '_weights_idx')
                if index is not None:
                    # Block-sparse layers list the input blocks they use. This model uses all of them.
                    blocks = index.reshape(outputs // 8, 1 + inputs // 4)
                    assert (blocks[:, 0] == inputs // 4).all() and (blocks[:, 1:] == np.arange(0, inputs, 4)).all()
                # Blocks of 8 outputs, then 4 inputs at a time.
                weights = source[name + '_weights_int8'].reshape(outputs // 8, inputs // 4, 8, 4)
                out.write(weights.transpose(1, 3, 0, 2).tobytes())
                out.write(source[name + '_scale'].tobytes())
            else:
                weights = source[name + '_weights_float']
                assert weights.size == inputs * outputs
                out.write(weights.tobytes())
            out.write(source[name + '_bias'].tobytes())
            if name.endswith('_recurrent'):
                out.write(source[name + '_weights_diag'].tobytes())


if __name__ == '__main__':
    main(*sys.argv[1:])
