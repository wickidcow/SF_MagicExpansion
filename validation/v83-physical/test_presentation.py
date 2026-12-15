import copy
import unittest

from presentation import name_only, trace


def native(name):
    return {"value": {"entries": {"components": {"entries": {
        "minecraft:custom_name": {"type": "STRING", "value": name},
        "minecraft:lore": ["test"],
        "minecraft:custom_data": {"id": "unchanged"},
        "minecraft:custom_model_data": {"bits": "1234"}
    }}}}}


class TestNames(unittest.TestCase):
    def test_display_field_only(self):
        original = native("台建造器")
        translated = native("Builder")
        self.assertTrue(name_only(original, translated))
        self.assertEqual(original, native("台建造器"))
        for a, b in (("English", "New"), ("台建造器", "台建造器"), ("台建造器", "工具")):
            self.assertFalse(name_only(native(a), native(b)))
        for field in ("minecraft:lore", "minecraft:custom_data", "minecraft:custom_model_data"):
            changed = copy.deepcopy(translated)
            del changed["value"]["entries"]["components"]["entries"][field]
            self.assertFalse(name_only(original, changed))

    def test_require_matching_control_and_prediction(self):
        from pathlib import Path
        from tempfile import TemporaryDirectory
        row = dict(key="JEG_MULTI_BLOCK_BUILDER_ITEM_TEST", owner="JustEnoughGuide", storage="IDENTICAL")
        phases = dict(seed=[row], control=[dict(row)], settle=[dict(row, storage="DIFFERENT", presentation="IDENTICAL")])
        with TemporaryDirectory() as out:
            path = Path(out)
            for directory, name in (("source", "台建造器"), ("settled", "Builder")):
                (path / directory).mkdir()
                (path / directory / "0.bin").write_bytes(name.encode())
            def run():
                result = trace(path, phases,
                    lambda a,b: dict(source_sha256="a", imported_sha256="b", typed_differences=[dict(path="label")]),
                    lambda data: (None, None, native(data.decode())))
                return result[0]["verified"]
            self.assertTrue(run())
            for phase, key, bad in (("control", "storage", "DIFFERENT"), ("settle", "presentation", "UNEXPLAINED"),
                                    ("control", "owner", "Other"), ("settle", "key", "Other")):
                current = phases[phase][0]
                saved = current[key]
                current[key] = bad
                self.assertFalse(run())
                current[key] = saved
