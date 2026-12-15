import json
import tarfile
import tempfile
import unittest
from pathlib import Path

from capture_native_probe_failure import capture, digest


class CaptureTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.world = self.root / 'full-stack-smoke-world'
        self.world.mkdir()
        (self.world / 'poi').mkdir()
        (self.world / 'poi' / 'r.0.0.mca').write_bytes(b'original poi')
        (self.root / 'server.properties').write_text('level-name=full-stack-smoke-world\n')
        self.log = self.root / 'stacked-vivarium.console.log'
        self.log.write_text('normal stop\n')
        self.evidence = self.root / 'native-failure'

    def receipt(self):
        return json.loads((self.evidence / 'receipt.json').read_text())

    def test_clean_has_no_archive(self):
        self.assertEqual(0, capture(self.root, 'stacked-vivarium', 0))
        self.assertFalse(self.evidence.exists())

    def test_fault_captures_exact_world_before_next_boot(self):
        self.log.write_text('Thread failed main thread check: Accessing poi chunk off-main\n')
        self.assertEqual(1, capture(self.root, 'stacked-vivarium', 0))
        receipt = self.receipt()
        archive = self.evidence / 'failed-world.tar.gz'
        self.assertTrue(receipt['complete_world_archive'])
        self.assertEqual(digest(archive), receipt['archive_sha256'])
        (self.world / 'poi' / 'r.0.0.mca').write_bytes(b'later state')
        with tarfile.open(archive) as bundle:
            self.assertEqual(b'original poi', bundle.extractfile(
                'full-stack-smoke-world/poi/r.0.0.mca').read())
        with self.assertRaises(FileExistsError):
            capture(self.root, 'stacked-vivarium', 0)

    def test_nonzero_exit_captures_even_without_marker(self):
        self.assertEqual(1, capture(self.root, 'stacked-vivarium', 124))
        self.assertEqual(124, self.receipt()['java_exit'])
        self.assertTrue(self.receipt()['complete_world_archive'])

    def test_missing_log_fails(self):
        self.log.unlink()
        self.assertEqual(1, capture(self.root, 'stacked-vivarium', 0))
        self.assertIsNone(self.receipt()['console_sha256'])

    def test_wrong_world_refused(self):
        (self.root / 'server.properties').write_text('level-name=real-world\n')
        self.assertEqual(1, capture(self.root, 'stacked-vivarium', 1))
        self.assertFalse(self.receipt()['complete_world_archive'])
        self.assertFalse((self.evidence / 'failed-world.tar.gz').exists())

    def test_symlink_rejected(self):
        (self.world / 'outside').symlink_to('/etc/passwd')
        self.assertEqual(1, capture(self.root, 'stacked-vivarium', 1))
        self.assertFalse(self.receipt()['complete_world_archive'])
        self.assertFalse((self.evidence / 'failed-world.tar.gz').exists())


if __name__ == '__main__':
    unittest.main()
