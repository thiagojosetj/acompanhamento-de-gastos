"""Focused refusals and allowlist checks using only synthetic local files."""

import csv
import importlib.util
import io
from decimal import Decimal
from pathlib import Path
import stat
import tempfile
import unittest
import warnings
from zipfile import ZipFile, ZipInfo


spec = importlib.util.spec_from_file_location('package_windows', Path(__file__).with_name('package-windows.py'))
package = importlib.util.module_from_spec(spec)
spec.loader.exec_module(package)


def archive(entries):
    buffer = io.BytesIO()
    with ZipFile(buffer, 'w') as output:
        for name, content in entries:
            output.writestr(name, content)
    buffer.seek(0)
    return ZipFile(buffer)


def pg_entries():
    return [(name, b'synthetic') for name in sorted(package.PG_REQUIRED)] + [
        ('pgsql/lib/example.dll', b'synthetic'), ('pgsql/share/example.txt', b'synthetic'),
        ('pgsql/pgAdmin 4/excluded.exe', b'synthetic'), ('pgsql/include/excluded.h', b'synthetic')]


def jar_entries():
    return [('META-INF/MANIFEST.MF', b'Main-Class: org.springframework.boot.loader.launch.JarLauncher\r\n'
            b'Start-Class: br.com.acompanhamento.GastosApplication\r\n'),
            ('BOOT-INF/classes/br/com/acompanhamento/GastosApplication.class', b'synthetic'),
            ('BOOT-INF/classes/br/com/acompanhamento/integration/pluggy/PassportCheckConsole.class', b'synthetic'),
            ('BOOT-INF/lib/postgresql-42.7.10.jar', b'synthetic')]


class PackageWindowsTest(unittest.TestCase):
    def test_mobile_setup_guide_is_packaged_and_linked_from_start_page(self):
        local = Path(__file__).resolve().parent
        name = 'Configurar-Celular.html'
        self.assertIn(name, package.LOCAL_FILES)
        self.assertIn(f'href="{name}"', (local / '00-Comece-aqui.html').read_text(encoding='utf-8'))
        html = (local / name).read_text(encoding='utf-8')
        for text in ('href="Testar-Bancos.html"', 'Verificar-Celular.cmd', "connect-src 'none'", "form-action 'none'"):
            self.assertIn(text, html)
        # The instructions must also make sense without JavaScript or the optional Passport check.
        steps = ('perfil separado de testes', 'Abrir-Celular.cmd', 'certificado', 'login',
                 'lançamento fictício', 'Sair', 'tela de login', 'Enter', 'encerramento',
                 'nova janela privada', 'captura offline', 'perfil pessoal', 'Criar-Diario.cmd', 'Abrir-Diario.cmd',
                 'crie um lançamento fictício',
                 'Salvar-Copia.cmd', 'Restaurar-Copia.cmd', 'Abrir-Recuperado.cmd', 'integridade',
                 'quantidade de lançamentos', 'centavos', 'original intacto', 'data-step="pessoal"',
                 'Verificar-Bancos.cmd', 'Abrir-Bancos.cmd', 'Abrir-Bancos-Celular.cmd')
        cursor = 0
        for step in steps:
            position = html.find(step, cursor)
            self.assertGreaterEqual(position, 0, f'Missing or out-of-order guide step: {step}')
            cursor = position + len(step)

    def test_offline_rehearsal_is_built_from_the_checked_in_panel(self):
        root = Path(__file__).resolve().parents[2]
        with tempfile.TemporaryDirectory() as folder:
            page = package.bank_rehearsal(root, Path(folder).resolve())
            self.assertEqual(page.name, 'Testar-Bancos.html')
            html = page.read_text(encoding='utf-8')
            for text in ('Simulação offline', "connect-src 'none'", 'id="passport-agenda"', 'id="ofx-actions"'):
                self.assertIn(text, html)
            self.assertNotIn('@@script@@', html)

    def test_assisted_usb_only_ships_the_windows_launcher_and_java_source(self):
        self.assertEqual(set(package.ANDROID_FILES), {'Abrir-Android-USB.cmd', 'ClaraAndroid.java'})
        for name in package.ANDROID_FILES:
            self.assertTrue((Path(__file__).resolve().parents[1] / 'android' / name).is_file())

    def test_bank_spreadsheet_examples_are_explicit_synthetic_distribution_inputs(self):
        root = Path(__file__).resolve().parents[2]
        examples = {
            'Exemplo-BTG-Agosto-2026.csv': (';', 'Valor', 'Moeda', ('-42,75', '+123,40')),
            'Exemplo-Rico-Agosto-2026.csv': (',', 'Movimento', 'Moeda', ('-31,60', '+8,25')),
            'Exemplo-XP-Agosto-2026.csv': (';', 'Valor em reais', 'Moeda da transação', ('26,90', '-6,55')),
        }
        self.assertEqual({name for name in package.LOCAL_FILES if name.endswith('Agosto-2026.csv')}, set(examples))
        all_names = package.LOCAL_FILES + package.PREVIEW_FILES + package.ANDROID_FILES
        self.assertEqual(len(set(all_names)), len(all_names))
        guide = (root / 'scripts/local/00-Comece-aqui.html').read_text(encoding='utf-8')
        documentation = (root / 'docs/EXEMPLOS_BANCARIOS.md').read_text(encoding='utf-8')
        unique_values = set()
        for name, (separator, amount, currency, signed) in examples.items():
            with self.subTest(name=name):
                source = root / 'scripts/local' / name
                self.assertIn(name, guide)
                self.assertIn(name, documentation)
                self.assertLess(source.stat().st_size, 65536)
                with source.open(encoding='utf-8', newline='') as incoming:
                    rows = list(csv.DictReader(incoming, delimiter=separator))
                self.assertEqual(len(rows), 2)
                self.assertEqual(tuple(row[amount] for row in rows), signed)
                for row in rows:
                    self.assertEqual(row[currency], 'BRL')
                    self.assertTrue(any('fictíci' in value for value in row.values()))
                    unique_values.add(abs(Decimal(row[amount].replace(',', '.'))))
        self.assertEqual(len(unique_values), 6)

    def test_sandbox_launcher_is_separate_and_has_no_parameter_for_credentials(self):
        self.assertIn('Consultar-Sandbox.cmd', package.PREVIEW_FILES)
        launcher = Path(__file__).resolve().parents[1] / 'preview' / 'Consultar-Sandbox.cmd'
        content = launcher.read_text(encoding='ascii')
        self.assertIn('call .\\Abrir-Clara.cmd --pluggy-sandbox', content)
        self.assertNotIn('%*', content)
        self.assertNotIn('CLARA_SANDBOX_', content)

    def test_permission_check_uses_only_the_application_jar_and_a_fixed_flag(self):
        name = 'Verificar-Bancos.cmd'
        self.assertIn(name, package.LOCAL_FILES)
        self.assertNotIn(name, package.PREVIEW_FILES)
        local = Path(__file__).resolve().parent
        self.assertIn(name, (local / '00-Comece-aqui.html').read_text(encoding='utf-8'))
        launcher = (local / name).read_text(encoding='ascii')
        command = r'"%JDK%\bin\java.exe" -XX:-UsePerfData -jar "%~dp0app.jar" --verificar-passport'
        self.assertIn(command, launcher.splitlines())
        self.assertLess(launcher.index('if not "%~1"=="" goto usage'), launcher.index(command))
        for variable in ('JDK_JAVA_OPTIONS', 'JAVA_TOOL_OPTIONS', '_JAVA_OPTIONS', 'CLASSPATH'):
            self.assertLess(launcher.index(f'set "{variable}="'), launcher.index(command))
        for text in ('%*', 'CLARA_PASSPORT_', 'ClaraLocal.java', 'postgresql.jar', 'CLARA_DIARY'):
            self.assertNotIn(text, launcher)
        self.assertIn('exit /b %RESULT%', launcher)

    def test_personal_passport_launcher_is_local_only_and_accepts_no_credentials_as_arguments(self):
        self.assertIn('Abrir-Bancos.cmd', package.LOCAL_FILES)
        self.assertNotIn('Abrir-Bancos.cmd', package.PREVIEW_FILES)
        launcher = Path(__file__).resolve().parent / 'Abrir-Bancos.cmd'
        content = launcher.read_text(encoding='ascii')
        self.assertIn('ClaraLocal.java" banks', content)
        self.assertIn('if not "%~1"=="" goto usage', content)
        self.assertNotIn('%*', content)
        self.assertNotIn('CLARA_PASSPORT_', content)

    def test_private_mobile_launcher_and_checks_are_explicit_distribution_inputs(self):
        self.assertIn('Abrir-Celular.cmd', package.LOCAL_FILES)
        self.assertIn('ClaraTailnet.ps1', package.LOCAL_FILES)

    def test_mobile_readiness_is_packaged_as_a_separate_shortcut(self):
        launcher, script = 'Verificar-Celular.cmd', 'ClaraMobileReadiness.ps1'
        local = Path(__file__).resolve().parent
        for name in (launcher, script):
            self.assertIn(name, package.LOCAL_FILES)
            self.assertNotIn(name, package.PREVIEW_FILES + package.ANDROID_FILES)
            self.assertTrue((local / name).is_file())
        content = (local / launcher).read_text(encoding='ascii')
        self.assertIn(f'%~dp0{script}', content)
        self.assertIn('-NonInteractive', content)
        self.assertNotIn('%*', content)
        self.assertNotIn('-ExecutionPolicy', content)
        self.assertIn(launcher, (local / '00-Comece-aqui.html').read_text(encoding='utf-8'))

    def test_combined_launcher_is_explicit_and_excluded_from_preview_and_usb(self):
        name = 'Abrir-Bancos-Celular.cmd'
        self.assertIn(name, package.LOCAL_FILES)
        self.assertNotIn(name, package.PREVIEW_FILES + package.ANDROID_FILES)
        local = Path(__file__).resolve().parent
        content = (local / name).read_text(encoding='ascii')
        self.assertIn('ClaraLocal.java" banks-mobile', content)
        self.assertIn('if not "%~1"=="" goto usage', content)
        self.assertNotIn('%*', content)
        self.assertNotIn('CLARA_PASSPORT_', content)
        self.assertNotIn('--no-browser', content)
        self.assertIn('ClaraLocal.java" mobile', (local / 'Abrir-Celular.cmd').read_text(encoding='ascii'))
        self.assertIn('ClaraLocal.java" banks', (local / 'Abrir-Bancos.cmd').read_text(encoding='ascii'))
        self.assertIn(name, (local / '00-Comece-aqui.html').read_text(encoding='utf-8'))

    def test_postgres_input_accepts_parent_path_without_following_a_link(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary).resolve()
            nested = root / 'nested'
            nested.mkdir()
            source = root / 'postgres.zip'
            source.write_bytes(b'synthetic')
            self.assertEqual(package.input_path(nested / '..' / 'postgres.zip'), source)

    def test_refuses_an_unapproved_postgres_zip(self):
        with self.assertRaisesRegex(ValueError, 'SHA-256'):
            package.verify_postgres_digest(io.BytesIO(b'synthetic ZIP'))

    def test_copies_only_approved_postgres_subtrees_and_licenses(self):
        with archive(pg_entries()) as source:
            paths = {name for _, name in package.postgres_members(source)}
        self.assertEqual(paths, {'Clara/pg/' + name.removeprefix('pgsql/') for name in package.PG_REQUIRED}
                         | {'Clara/pg/lib/example.dll', 'Clara/pg/share/example.txt'})

    def test_refuses_unsafe_paths_before_copying(self):
        paths = ('../outside.txt', 'pgsql/bin/../outside.txt', '/pgsql/bin/absolute.exe',
                 'pgsql/bin/drive:stream', 'pgsql/bin/CON.txt', 'pgsql/bin/dir./x', 'pgsql/bin//x')
        for name in paths:
            with self.subTest(name=name), archive(pg_entries() + [(name, b'x')]) as source:
                with self.assertRaisesRegex(ValueError, 'Caminho impróprio'):
                    package.postgres_members(source)
        # ZipFile writing on Windows normalizes backslashes; inspect the original ZipInfo name instead.
        with self.assertRaisesRegex(ValueError, 'Caminho impróprio'):
            package.safe_member(ZipInfo('pgsql/bin\\outside.txt'))

    def test_refuses_symlink_entries_and_case_collisions(self):
        link = ZipInfo('pgsql/bin/link.exe')
        link.create_system = 3
        link.external_attr = (stat.S_IFLNK | 0o777) << 16
        with archive(pg_entries() + [(link, b'../outside')]) as source:
            with self.assertRaisesRegex(ValueError, 'Tipo de entrada'):
                package.postgres_members(source)
        with archive(pg_entries() + [('pgsql/BIN/POSTGRES.exe', b'x'), ('pgsql/bin/POSTGRES.EXE', b'x')]) as source:
            with self.assertRaisesRegex(ValueError, 'duplicada'):
                package.postgres_members(source)

    def test_refuses_missing_postgres_executable_and_file_directory_conflict(self):
        with archive([entry for entry in pg_entries() if entry[0] != 'pgsql/bin/pg_restore.exe']) as source:
            with self.assertRaisesRegex(ValueError, 'incompleta'):
                package.postgres_members(source)
        with archive(pg_entries() + [('pgsql/lib/example.dll/child', b'x')]) as source:
            with self.assertRaisesRegex(ValueError, 'Conflito'):
                package.postgres_members(source)

    def test_refuses_jars_without_the_production_application_or_with_demo_entries(self):
        with archive(jar_entries()) as source:
            self.assertEqual(package.jdbc_member(source), 'BOOT-INF/lib/postgresql-42.7.10.jar')
        cases = [jar_entries()[1:], jar_entries() + [('BOOT-INF/classes/br/com/gastosdemo/Demo.class', b'x')],
                 jar_entries() + [('BOOT-INF/classes/review-demo/index.html', b'x')],
                 jar_entries() + [('BOOT-INF/lib/postgresql-42.7.1.jar', b'x')],
                 jar_entries()[:-1]]
        for entries in cases:
            with self.subTest(entries=entries), archive(entries) as source:
                with self.assertRaises(ValueError):
                    package.jdbc_member(source)

    def test_refuses_a_jar_without_the_passport_console_in_its_package(self):
        previous = [entry for entry in jar_entries() if not entry[0].endswith('/PassportCheckConsole.class')]
        misplaced = ('BOOT-INF/classes/br/com/acompanhamento/PassportCheckConsole.class', b'synthetic')
        for entries in (previous, previous + [misplaced]):
            with self.subTest(entries=entries), archive(entries) as source:
                with self.assertRaisesRegex(ValueError, 'Verificar-Bancos'):
                    package.jdbc_member(source)

    def test_requires_the_exact_tracked_resources(self):
        config = {'application.properties': b'mode=test'}
        base = jar_entries() + [('BOOT-INF/classes/application.properties', b'mode=test')]
        with archive(base) as source:
            package.verify_app_files(source, config)
        for entries in (jar_entries(), base + [('BOOT-INF/classes/application-local.properties', b'extra')],
                        base + [('local.txt', b'extra')], jar_entries() + [('BOOT-INF/classes/application.properties', b'changed')]):
            with self.subTest(names=[name for name, _ in entries]), archive(entries) as source:
                with self.assertRaises(ValueError):
                    package.verify_app_files(source, config)

    def test_refuses_duplicate_jar_entry(self):
        with warnings.catch_warnings():
            warnings.simplefilter('ignore', UserWarning)
            with archive(jar_entries() + [jar_entries()[0]]) as source:
                with self.assertRaisesRegex(ValueError, 'duplicada'):
                    package.jdbc_member(source)

    def test_requires_a_unique_jar_in_the_build_directory(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary).resolve()
            target = root / 'backend/target'
            target.mkdir(parents=True)
            (root / 'gastos-outside.jar').write_bytes(b'dummy')
            with self.assertRaises(ValueError):
                package.application_jar(root)
            first = target / 'gastos-test.jar'
            first.write_bytes(b'dummy')
            self.assertEqual(package.application_jar(root), first)
            (target / 'gastos-extra.jar').write_bytes(b'dummy')
            with self.assertRaises(ValueError):
                package.application_jar(root)

    def test_refuses_outputs_in_any_git_tree_or_existing_file(self):
        with tempfile.TemporaryDirectory() as temporary:
            outer = Path(temporary).resolve()
            root = outer / 'repo'
            root.mkdir()
            (root / '.git').mkdir()
            other = outer / 'other'
            other.mkdir()
            (other / '.git').write_text('gitdir: synthetic', encoding='utf-8')
            existing = outer / 'existing.zip'
            existing.write_bytes(b'keep')
            for refused in (root / 'out.zip', other / 'out.zip', existing, outer / 'not-a-zip.txt',
                            outer / 'CON.zip', outer / 'file:alternate.zip'):
                with self.subTest(refused=refused), self.assertRaises(ValueError):
                    package.output_path(root, refused)
            self.assertEqual(existing.read_bytes(), b'keep')
            self.assertEqual(package.output_path(root, outer / 'new.zip'), outer / 'new.zip')

    def test_publication_never_overwrites_even_if_target_appeared_after_validation(self):
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary)
            staged, destination = directory / 'staged.zip', directory / 'destination.zip'
            staged.write_bytes(b'package')
            destination.write_bytes(b'keep')
            with self.assertRaises(FileExistsError):
                package.publish(staged, destination)
            self.assertEqual(destination.read_bytes(), b'keep')
            new = directory / 'new.zip'
            package.publish(staged, new)
            self.assertEqual(new.read_bytes(), b'package')
            self.assertFalse(staged.exists())


if __name__ == '__main__':
    unittest.main()
