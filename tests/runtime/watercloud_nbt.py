"""Independent strict native-item receipt reader; never rewrites game data."""
import base64
import gzip
import json
import struct
import zlib


class StrictNBT:
    def __init__(self, data):
        if len(data) > 8 * 1024 * 1024:
            raise ValueError('Native fixture NBT exceeds its bounded receipt size')
        self.data = data
        self.position = 0

    def take(self, size):
        if size < 0 or self.position + size > len(self.data):
            raise ValueError('Truncated native NBT')
        value = self.data[self.position:self.position + size]
        self.position += size
        return value

    def count(self):
        value = struct.unpack('>i', self.take(4))[0]
        if value < 0 or value > 100_000:
            raise ValueError('Invalid native NBT collection size')
        return value

    def string(self):
        # Preserve the exact encoded string bytes, including component content.
        return self.take(struct.unpack('>H', self.take(2))[0])

    def body(self, kind, depth=0):
        if depth > 128:
            raise ValueError('Native NBT nesting exceeds the fixture bound')
        if kind in (1, 2, 3, 4, 5, 6):
            return self.take({1: 1, 2: 2, 3: 4, 4: 8, 5: 4, 6: 8}[kind])
        if kind in (7, 11, 12):
            length = self.count()
            return length, self.take(length * {7: 1, 11: 4, 12: 8}[kind])
        if kind == 8:
            return self.string()
        if kind == 9:
            child = self.take(1)[0]
            length = self.count()
            if child > 12 or (child == 0 and length != 0):
                raise ValueError('Invalid native NBT list element type')
            return child, tuple(self.body(child, depth + 1) for _ in range(length))
        if kind == 10:
            fields = {}
            while (child := self.take(1)[0]) != 0:
                name = self.string()
                if name in fields:
                    raise ValueError('Duplicate native NBT compound key')
                fields[name] = child, self.body(child, depth + 1)
            # Only unordered compound-key serialization order is disregarded.
            return tuple(sorted(fields.items()))
        raise ValueError('Unknown native NBT tag type')

    def read(self):
        kind = self.take(1)[0]
        if kind != 10:
            raise ValueError('Native item must have a named compound root')
        result = kind, self.string(), self.body(kind)
        if self.position != len(self.data):
            raise ValueError('Trailing native NBT data')
        return result


def native_item(encoded):
    raw = base64.b64decode(encoded, validate=True)
    if not raw:
        return None
    if len(raw) > 4 * 1024 * 1024:
        raise ValueError('Compressed native fixture receipt is too large')
    inflater = zlib.decompressobj(16 + zlib.MAX_WBITS)
    data = inflater.decompress(raw, 8 * 1024 * 1024 + 1)
    if not inflater.eof or inflater.unused_data or inflater.unconsumed_tail:
        raise ValueError('Incomplete or trailing compressed native data')
    return StrictNBT(data).read()


def negative_controls():
    def text(value):
        value = value.encode()
        return struct.pack('>H', len(value)) + value

    def tag(kind, name, value):
        return bytes([kind]) + text(name) + value

    def root(fields):
        return b'\x0a\x00\x00' + b''.join(fields) + b'\x00'

    fields = [
        tag(3, 'count', struct.pack('>i', 37)),
        tag(3, 'typed_pdc', struct.pack('>i', 731)),
        tag(4, 'ledger', struct.pack('>q', 0x1020304050607080)),
        tag(7, 'bytes', struct.pack('>i', 3) + b'\x00\x01\xff'),
        tag(9, 'ordered', b'\x08' + struct.pack('>i', 2) + text('A') + text('B')),
        tag(8, 'hover', text('original')),
        tag(5, 'float', struct.pack('>f', 0.0)),
        tag(6, 'double', struct.pack('>d', 0.125)),
        tag(11, 'integers', struct.pack('>iii', 2, 731, -19)),
        tag(12, 'longs', struct.pack('>iqq', 2, 0x1020304050607080, -19)),
    ]
    expected = StrictNBT(root(fields)).read()
    assert expected == StrictNBT(root(list(reversed(fields)))).read()
    mutations = [
        (0, tag(3, 'count', struct.pack('>i', 36))),
        (1, tag(4, 'typed_pdc', struct.pack('>q', 731))),
        (2, tag(4, 'ledger', struct.pack('>q', 0x1020304050607081))),
        (3, tag(7, 'bytes', struct.pack('>i', 3) + b'\x00\x01\xfe')),
        (4, tag(9, 'ordered', b'\x08' + struct.pack('>i', 2) + text('B') + text('A'))),
        (5, tag(8, 'hover', text('changed'))),
        (6, tag(5, 'float', struct.pack('>f', -0.0))),
        (7, tag(6, 'double', struct.pack('>d', 0.25))),
        (8, tag(11, 'integers', struct.pack('>iii', 2, 731, -18))),
        (9, tag(12, 'longs', struct.pack('>iqq', 2, 0x1020304050607081, -19))),
    ]
    for index, replacement in mutations:
        changed = fields.copy()
        changed[index] = replacement
        assert expected != StrictNBT(root(changed)).read(), 'Typed native mutation was ignored'
    malformed = [root(fields + [fields[0]]), root(fields) + b'\x00', root(fields)[:-1],
                 root([tag(9, 'bad', b'\x03' + struct.pack('>i', -1))]),
                 root([tag(13, 'unknown', b'')])]
    for data in malformed:
        try:
            StrictNBT(data).read()
        except ValueError:
            pass
        else:
            raise AssertionError('Malformed/duplicate/trailing native data was accepted')
    compressed = gzip.compress(root(fields), mtime=0)
    assert native_item(base64.b64encode(compressed).decode()) == expected
    for bad in (compressed + b'\x00', compressed + compressed):
        try:
            native_item(base64.b64encode(bad).decode())
        except ValueError:
            pass
        else:
            raise AssertionError('Trailing compressed data was accepted')
    return {'typed_mutations_rejected': len(mutations), 'malformed_inputs_rejected': len(malformed) + 2}


def verify_reload_receipts(evidence, expected_slots):
    assert expected_slots == 43, 'Both reviewed native runtimes require the complete 43-slot layout'
    controls = negative_controls()
    def unique_fields(pairs):
        result = {}
        for key, value in pairs:
            if key in result:
                raise ValueError('Duplicate native receipt JSON field')
            result[key] = value
        return result
    inventory = sorted(evidence.glob('reload-native-bytes-*.json'))
    worlds = sorted(evidence.glob('restart-world-native-bytes-*.json'))
    assert len(inventory) == 4, 'Require logout, respawn and both separate-JVM item receipts'
    assert len(worlds) == 2, 'Require both separate-JVM world receipts'
    records = 0
    reordered = 0
    for path in inventory:
        data = json.loads(path.read_text(), object_pairs_hook=unique_fields)
        assert set(data) == {str(slot) for slot in range(expected_slots)}, 'Require every native player storage/equipment slot'
        for record in data.values():
            assert native_item(record['before']) == native_item(record['after']), path
            records += 1
            reordered += record['before'] != record['after']
    for path in worlds:
        data = json.loads(path.read_text(), object_pairs_hook=unique_fields)
        def counts(values):
            result = {}
            for encoded, amount in values.items():
                assert type(amount) is int and amount > 0
                key = native_item(encoded)
                assert key is not None
                result[key] = result.get(key, 0) + amount
            return result
        assert counts(data['before']) == counts(data['after']), path
    return {**controls, 'inventory_slots_verified': records, 'compound_order_changed': reordered,
            'native_inventory_size': expected_slots, 'world_ledgers_verified': len(worlds)}
