"""Offline checks for the remote server.properties update helper."""
import importlib.util
import io
import hashlib
import json
import unittest
from unittest.mock import patch
from pathlib import Path

MODULE_PATH = Path(__file__).with_name('remote-deploy.py')
spec = importlib.util.spec_from_file_location('remote_deploy', MODULE_PATH)
remote_deploy = importlib.util.module_from_spec(spec)
spec.loader.exec_module(remote_deploy)


class MemorySftp:
    def __init__(self, files, fail_target=None, no_posix=False, fail_rename=None):
        self.files = dict(files)
        self.fail_target = fail_target
        self.operations = []
        self.no_posix = no_posix
        self.fail_rename = fail_rename

    def open(self, path, mode):
        self.operations.append(('open', path, mode))
        if mode == 'rb':
            return io.BytesIO(self.files[path])
        return _WriteBuffer(self, path)

    def stat(self, path):
        if path not in self.files:
            raise FileNotFoundError(path)
        return object()

    def mkdir(self, path):
        self.operations.append(('mkdir', path))

    def posix_rename(self, source, destination):
        self.operations.append(('posix_rename', source, destination))
        if destination == self.fail_target or self.no_posix:
            raise OSError('atomic rename unavailable')
        self.files[destination] = self.files.pop(source)

    def rename(self, source, destination):
        self.operations.append(('rename', source, destination))
        if (source, destination) == self.fail_rename or (destination == self.fail_target and not source.endswith('.govnoshevanie2-previous.tmp')):
            raise OSError('rename failed')
        if destination in self.files:
            raise FileExistsError(destination)
        self.files[destination] = self.files.pop(source)

    def remove(self, path):
        self.operations.append(('remove', path))
        self.files.pop(path, None)


class _WriteBuffer(io.BytesIO):
    def __init__(self, sftp, path):
        super().__init__()
        self.sftp = sftp
        self.path = path

    def close(self):
        if not self.closed:
            self.sftp.files[self.path] = self.getvalue()
        super().close()


class PausePropertyTests(unittest.TestCase):
    def setUp(self):
        self.original = (
            b'# config\r\n'
            b'motd=\\u00a7b\\u0413\\u043e\\u0432\\u043d\\u043e\r\n'
            b'view-distance=8\r\n'
            b'pause-when-empty-seconds=0\r\n'
            b'max-players=20\r\n'
        )

    def test_updates_only_target_and_keeps_exact_backup(self):
        sftp = MemorySftp({'server.properties': self.original})
        self.assertTrue(remote_deploy.update_pause_when_empty(sftp))
        expected = self.original.replace(b'pause-when-empty-seconds=0', b'pause-when-empty-seconds=1')
        self.assertEqual(sftp.files['server.properties'], expected)
        self.assertEqual(sftp.files['backups/govnoshevanie2-mod/previous-server.properties'], self.original)

    def test_missing_key_appends_using_lf_after_unterminated_line(self):
        original = b'motd=\\u0410'
        sftp = MemorySftp({'server.properties': original})
        self.assertTrue(remote_deploy.update_pause_when_empty(sftp))
        self.assertEqual(sftp.files['server.properties'], original + b'\n' + b'pause-when-empty-seconds=1\n')
        self.assertEqual(sftp.files['backups/govnoshevanie2-mod/previous-server.properties'], original)

    def test_missing_key_appends_to_empty_file(self):
        sftp = MemorySftp({'server.properties': b''})
        self.assertTrue(remote_deploy.update_pause_when_empty(sftp))
        self.assertEqual(sftp.files['server.properties'], b'pause-when-empty-seconds=1\n')

    def test_missing_key_keeps_crlf_style(self):
        original = b'motd=\\u0410\r\nview-distance=8\r\n'
        sftp = MemorySftp({'server.properties': original})
        self.assertTrue(remote_deploy.update_pause_when_empty(sftp))
        self.assertEqual(sftp.files['server.properties'], original + b'pause-when-empty-seconds=1\r\n')

    def test_duplicate_keys_fail_without_writing(self):
        original = b'pause-when-empty-seconds=0\npause-when-empty-seconds=0\n'
        sftp = MemorySftp({'server.properties': original})
        with self.assertRaisesRegex(RuntimeError, 'duplicate'):
            remote_deploy.update_pause_when_empty(sftp)
        self.assertEqual(sftp.files, {'server.properties': original})

    def test_idempotent_without_backup_or_rewrite(self):
        original = self.original.replace(b'pause-when-empty-seconds=0', b'pause-when-empty-seconds=1')
        sftp = MemorySftp({'server.properties': original})
        self.assertFalse(remote_deploy.update_pause_when_empty(sftp))
        self.assertEqual(sftp.files, {'server.properties': original})
        self.assertFalse(any(op[0] == 'posix_rename' for op in sftp.operations))

    def test_failed_config_rename_keeps_original_and_previous_backup(self):
        sftp = MemorySftp({'server.properties': self.original}, fail_target='server.properties')
        with self.assertRaisesRegex(RuntimeError, 'original kept'):
            remote_deploy.update_pause_when_empty(sftp)
        self.assertEqual(sftp.files['server.properties'], self.original)
        self.assertEqual(sftp.files['backups/govnoshevanie2-mod/previous-server.properties'], self.original)
        self.assertNotIn('server.properties.govnoshevanie2-update.tmp', sftp.files)

    def test_failed_backup_rename_keeps_original(self):
        backup = 'backups/govnoshevanie2-mod/previous-server.properties'
        sftp = MemorySftp({'server.properties': self.original}, fail_target=backup)
        with self.assertRaisesRegex(RuntimeError, 'original kept'):
            remote_deploy.update_pause_when_empty(sftp)
        self.assertEqual(sftp.files['server.properties'], self.original)

    def test_standard_sftp_fallback_replaces_existing_config_and_backup(self):
        backup = 'backups/govnoshevanie2-mod/previous-server.properties'
        sftp = MemorySftp({'server.properties': self.original, backup: b'older backup'}, no_posix=True)
        self.assertTrue(remote_deploy.update_pause_when_empty(sftp))
        self.assertEqual(sftp.files[backup], self.original)
        self.assertEqual(sftp.files['server.properties'], self.original.replace(b'seconds=0', b'seconds=1'))
        self.assertEqual(set(sftp.files), {'server.properties', backup})

    def test_standard_sftp_failure_rolls_original_back(self):
        sftp = MemorySftp({'server.properties': self.original}, no_posix=True,
                          fail_rename=('server.properties.govnoshevanie2-update.tmp', 'server.properties'))
        with self.assertRaisesRegex(RuntimeError, 'original kept'):
            remote_deploy.update_pause_when_empty(sftp)
        self.assertEqual(sftp.files['server.properties'], self.original)
        self.assertNotIn('server.properties.govnoshevanie2-previous.tmp', sftp.files)

    def test_interrupted_recovery_file_is_preserved(self):
        retired = 'server.properties.govnoshevanie2-previous.tmp'
        sftp = MemorySftp({'server.properties': self.original, retired: b'recovery'}, no_posix=True)
        with self.assertRaisesRegex(RuntimeError, 'original kept'):
            remote_deploy.update_pause_when_empty(sftp)
        self.assertEqual(sftp.files[retired], b'recovery')
        self.assertEqual(sftp.files['server.properties'], self.original)


class ForcedStopProofTests(unittest.TestCase):
    def setUp(self):
        self.tail = 'stopped production log'
        self.proof = {'user_authorized': True, 'panel_state': 'offline',
                      'observed_at_epoch': 990,
                      'log_tail_sha256': hashlib.sha256(self.tail.encode()).hexdigest()}

    def verify(self, changes=None, tail=None):
        value = self.proof | (changes or {})
        with patch.object(Path, 'read_text', return_value=json.dumps(value)), patch.object(remote_deploy.time, 'time', return_value=1000):
            remote_deploy.confirm_forced_stop('proof.json', self.tail if tail is None else tail)

    def test_explicit_fresh_offline_proof_accepts_exact_log(self):
        self.verify()

    def test_missing_authorization_running_stale_and_future_proof_rejected(self):
        for value in ({'user_authorized': False}, {'panel_state': 'running'},
                      {'observed_at_epoch': 699}, {'observed_at_epoch': 1001}):
            with self.subTest(value=value), self.assertRaises(RuntimeError):
                self.verify(value)

    def test_restart_or_other_log_change_invalidates_proof(self):
        with self.assertRaises(RuntimeError):
            self.verify(tail=self.tail + '\nStarting minecraft server version 26.3')


if __name__ == '__main__':
    unittest.main()
