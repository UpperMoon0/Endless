import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

import render_smoke_test as smoke


class RenderSmokeTest(unittest.TestCase):
    def test_oculus_regression_requires_actual_loaded_version(self):
        self.record.update(oculus=True, oculusVersion='1.8.0')
        self.write()
        with self.assertRaisesRegex(RuntimeError, 'loaded Oculus version'):
            smoke.validate(self.root, self.request, True, oculus_version='1.7.0')

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.request = {'shots': [{'name': 'fixture-1000000'}]}
        self.record = dict(file='fixture-1000000.png', fixtureY=1_000_000,
                           embeddium=True, oculus=False, shadersActive=False, dimension='minecraft:overworld',
                           width=640, height=360, sampledColors=100, markerPixels=30, chestPixels=7,
                           frameTimeP95Ms=12, renderThreadAllocatedBytes=1024,
                           compatibilityRegressions='dense roof edits, complete mesh output, '
                           'unload/cancel/late upload, distant sky page/removal, snapshot halo')
        self.record['nativeRegressionMeasurements'] = {name + suffix: 10
            for name in ('completeMeshing', 'chunkLifecycle', 'denseRoof', 'skyPageBurst')
            for suffix in ('Ms', 'RenderThreadBytes')}
        self.record['nativeRegressionMeasurements'].update(denseBurstFrames=120, denseBurstEdits=7680,
            denseBurstNotifications=130560, denseBurstRefreshedColumns=1080,
            globalRendererLifecycle=True, offThreadRebuild=True,
            verticalLodNativeFog=True, verticalLodGpu='pixels, edits, camera anchor, far/native depth and GL state restoration')
        (self.root / self.record['file']).write_bytes(b'fixture')

    def write(self, records=None):
        (self.root / 'capture-manifest.json').write_text(json.dumps(
            records if records is not None else [self.record]))

    def test_complete_receipt(self):
        self.write()
        self.assertEqual(1, len(smoke.validate(self.root, self.request, False)))

    def test_requires_vertical_lod_depth_and_state_receipt(self):
        self.record['nativeRegressionMeasurements'].pop('verticalLodGpu')
        self.write()
        with self.assertRaisesRegex(RuntimeError,'Vertical LOD GPU'):
            smoke.validate(self.root,self.request,False)

    def test_return_capture_requires_reopened_world(self):
        self.record.update(file='fixture-return.png', fixtureY=320)
        self.request = {'shots': [{'name': 'fixture-return'}]}
        (self.root / self.record['file']).write_bytes(b'fixture')
        self.write()
        with self.assertRaisesRegex(RuntimeError, 'native renderer world rejoin'):
            smoke.validate(self.root, self.request, False)
        self.record['sameJvmRejoin'] = True
        self.write()
        self.assertEqual(1, len(smoke.validate(self.root, self.request, False)))

    def test_requires_global_renderer_lifecycle_receipt(self):
        self.record['nativeRegressionMeasurements'].pop('globalRendererLifecycle')
        self.write()
        with self.assertRaisesRegex(RuntimeError, 'Global renderer lifecycle regression receipt missing'):
            smoke.validate(self.root, self.request, False)

    def test_requires_off_thread_rebuild_receipt(self):
        self.record['nativeRegressionMeasurements'].pop('offThreadRebuild')
        self.write()
        with self.assertRaisesRegex(RuntimeError, 'Off-thread rebuild regression receipt missing'):
            smoke.validate(self.root, self.request, False)

    def test_requires_edge_and_dense_regressions(self):
        self.record['compatibilityRegressions'] = 'complete mesh output'
        self.write()
        with self.assertRaisesRegex(RuntimeError, 'regression receipt'):
            smoke.validate(self.root, self.request, False)

    def test_rejects_wrong_renderer_and_blank_frame(self):
        for changes in (dict(oculus=True), dict(embeddium=False), dict(shadersActive=True), dict(sampledColors=1), dict(markerPixels=0), dict(chestPixels=0)):
            saved = self.record.copy()
            self.record.update(changes)
            self.write()
            with self.assertRaises(RuntimeError):
                smoke.validate(self.root, self.request, False)
            self.record = saved

    def test_requires_complete_unique_captures(self):
        for records in ([], [self.record, self.record]):
            self.write(records)
            with self.assertRaisesRegex(RuntimeError, 'Missing or duplicate'):
                smoke.validate(self.root, self.request, False)

    def test_requires_native_allocation_and_burst_measurements(self):
        self.record['nativeRegressionMeasurements'].pop('skyPageBurstRenderThreadBytes')
        self.write()
        with self.assertRaisesRegex(RuntimeError, 'measurements missing'):
            smoke.validate(self.root, self.request, False)

    def test_dimension_transition_requires_shutdown_receipt(self):
        self.record.update(file='fixture-nether.png', dimension='minecraft:the_nether', fixtureY=512,
                           managerLifecycle='not requested', compatibilityRegressions=
                           'complete mesh output, unload/cancel/late upload, no-skylight dimension skip')
        self.request = {'shots': [{'name': 'fixture-nether'}]}
        (self.root / self.record['file']).write_bytes(b'fixture')
        self.write()
        with self.assertRaisesRegex(RuntimeError, 'lifecycle receipt'):
            smoke.validate(self.root, self.request, False)
        self.record['managerLifecycle'] = 'old manager/cache replaced; workers stopped; GPU resources released'
        self.write()
        self.assertEqual(1, len(smoke.validate(self.root, self.request, False)))

    def test_dense_roof_requires_light_decrease_and_exact_recovery(self):
        self.record['fixtureY'] = -80
        values = self.record['nativeRegressionMeasurements']
        for inserted, removed in ((15, 15), (0, 14), (-1, 15)):
            values.update(denseRoofExposedSky=15, denseRoofInsertedSky=inserted, denseRoofRemovedSky=removed)
            self.write()
            with self.assertRaisesRegex(RuntimeError, 'lighting values'):
                smoke.validate(self.root, self.request, False)
        values.update(denseRoofInsertedSky=0, denseRoofRemovedSky=15)
        self.write()
        self.assertEqual(1, len(smoke.validate(self.root, self.request, False)))

    def test_sustained_dense_edits_require_real_frame_measurements(self):
        self.record['file'] = 'fixture-512.png'
        self.record['fixtureY'] = 512
        self.request = {'shots': [{'name': 'fixture-512'}]}
        (self.root / self.record['file']).write_bytes(b'fixture')
        self.write()
        with self.assertRaisesRegex(RuntimeError, 'Sustained dense-edit'):
            smoke.validate(self.root, self.request, False)
        self.record['denseEditWorkload'] = dict(frames=120, edits=7680, dirtyNotifications=130680,
            frameTimeP95Ms=20, renderThreadAllocatedBytes=2048)
        for ratio in (None, 1.21, 0):
            if ratio is not None:
                self.record['denseCloneComparison'] = dict(pairs=20, clonesPerBatch=128, nativeNs=100,
                                                           adapterNs=110, medianRatio=ratio)
            self.write()
            with self.assertRaisesRegex(RuntimeError, 'Dense clone comparison'):
                smoke.validate(self.root, self.request, False)
        self.record['denseCloneComparison']['medianRatio'] = 1.1
        self.write()
        self.assertEqual(1, len(smoke.validate(self.root, self.request, False)))

    def test_dense_burst_rejects_repeated_column_work(self):
        self.record['nativeRegressionMeasurements']['denseBurstRefreshedColumns'] = 1081
        self.write()
        with self.assertRaisesRegex(RuntimeError, 'batching receipt'):
            smoke.validate(self.root, self.request, False)

    def modern_receipt(self):
        self.record['sodium'] = True
        self.record['compatibilityRegressions'] = self.record['compatibilityRegressions'].replace(
            'unload/cancel/late upload', 'chunk unload/reload')
        self.record['nativeRegressionMeasurements'].update(completeMeshBytes=1024, queuedMeshHeight=62500,
            activeMeshCancellationPolls=2, lateUploadFiltered=True, logicalBoundsWithDenseCore=True)

    def test_modern_logical_bounds_cannot_widen_dense_geometry(self):
        self.modern_receipt()
        self.record['nativeRegressionMeasurements']['logicalBoundsWithDenseCore'] = False
        self.write()
        with self.assertRaisesRegex(RuntimeError, 'Logical world bounds'):
            smoke.validate(self.root, self.request, False, 'neoforge-26.1.2', 'sodium')

    def test_modern_lifecycle_requires_active_cancel_and_late_filter(self):
        self.modern_receipt()
        self.record['nativeRegressionMeasurements']['lateUploadFiltered'] = False
        self.write()
        with self.assertRaisesRegex(RuntimeError, 'cancellation/late upload'):
            smoke.validate(self.root, self.request, False, 'fabric-1.21.1', 'sodium')

    def test_modern_renderer_requires_complete_native_mesh(self):
        self.modern_receipt()
        self.record['nativeRegressionMeasurements']['completeMeshBytes'] = 0
        self.write()
        with self.assertRaisesRegex(RuntimeError, 'Complete native mesh'):
            smoke.validate(self.root, self.request, False, 'fabric-1.21.1', 'sodium')

    def test_modern_queue_rejects_absolute_height_alias(self):
        self.modern_receipt()
        self.record['nativeRegressionMeasurements']['queuedMeshHeight'] = 36
        self.write()
        with self.assertRaisesRegex(RuntimeError, 'queue height'):
            smoke.validate(self.root, self.request, False, 'neoforge-26.1.2', 'sodium')
        self.record['nativeRegressionMeasurements']['queuedMeshHeight'] = 62500
        self.write()
        self.assertEqual(1, len(smoke.validate(self.root, self.request, False, 'neoforge-26.1.2', 'sodium')))

    def test_embeddium_port_requires_native_sort_precision(self):
        self.modern_receipt()
        self.write()
        with self.assertRaisesRegex(RuntimeError, 'sort regression'):
            smoke.validate(self.root, self.request, False, 'neoforge-1.21.1')

    def test_active_shader_receipt_requires_expected_pipeline(self):
        self.modern_receipt()
        self.request['expectShaders'] = True
        self.record.update(shadersActive=True, shaderPack='ComplementaryReimagined_r5.9.3.zip', markerPixels=0,
            shaderPipeline='net.irisshaders.iris.pipeline.IrisRenderingPipeline')
        self.write()
        self.assertEqual(1, len(smoke.validate(self.root, self.request, False, 'fabric-1.21.1', 'sodium')))
        for pipeline in ('', 'net.irisshaders.iris.pipeline.VanillaRenderingPipeline'):
            self.record['shaderPipeline'] = pipeline
            self.write()
            with self.assertRaisesRegex(RuntimeError, 'actual Iris shader pipeline'):
                smoke.validate(self.root, self.request, False, 'fabric-1.21.1', 'sodium')
        self.record['shaderPipeline'] = 'net.irisshaders.iris.pipeline.IrisRenderingPipeline'
        self.record['shaderPack'] = ''
        self.write()
        with self.assertRaisesRegex(RuntimeError, 'Complementary'):
            smoke.validate(self.root, self.request, False, 'fabric-1.21.1', 'sodium')

    def test_fresh_mode_refuses_existing_world(self):
        instance = self.root / 'instance'
        save = instance / '.minecraft/saves/Preserve/level.dat'
        save.parent.mkdir(parents=True)
        save.write_bytes(b'keep')
        result = subprocess.run([
            sys.executable, str(smoke.ROOT / 'tools/capture_shader_preview.py'),
            '--instance', str(instance), '--output', str(self.root / 'out'),
            '--world', 'Preserve', '--fixture-only', '--create-world',
        ], capture_output=True, text=True)
        self.assertNotEqual(0, result.returncode)
        self.assertIn('already exists', result.stderr)
        self.assertEqual(b'keep', save.read_bytes())

    def test_prepare_uses_generated_world_and_preserves_saved_worlds(self):
        instance = self.root / 'instance'
        save = instance / '.minecraft/saves/Keep This World/level.dat'
        save.parent.mkdir(parents=True)
        save.write_bytes(b'preserved')
        request = smoke.prepare(instance, self.root / 'evidence')
        self.assertTrue(request['createWorld'])
        self.assertEqual(set(smoke.SHOTS), {shot['name'] for shot in request['shots']})
        self.assertFalse(any('tower' in shot['name'] for shot in request['shots']))
        self.assertEqual(b'preserved', save.read_bytes())
        self.assertEqual(640, request['width'])
        self.assertEqual({'minBuildHeight': -8_000_000, 'maxBuildHeight': 8_000_000},
                         json.loads((instance / '.minecraft/config/endless.json').read_text())['buildHeight'])

    def test_disabled_profile_clears_previous_active_shader_selection(self):
        instance = self.root / 'instance'
        for name in ('iris.properties', 'oculus.properties'):
            config = instance / '.minecraft/config' / name
            config.parent.mkdir(parents=True, exist_ok=True)
            config.write_text('enableShaders=true\nshaderPack=OldPack.zip\n')
            smoke.prepare(instance, self.root / 'evidence', shader_config=name)
            self.assertEqual('enableShaders=false\n', config.read_text())

    def test_active_pack_selects_the_requested_shader_loader(self):
        pack = self.root / 'Complementary.zip'
        pack.write_bytes(b'fixture pack')
        for name in ('iris.properties', 'oculus.properties'):
            instance = self.root / name
            request = smoke.prepare(instance, self.root / 'evidence', shader_pack=pack, shader_config=name)
            self.assertTrue(request['expectShaders'])
            self.assertEqual('enableShaders=true\nshaderPack=Complementary.zip\n',
                (instance / '.minecraft/config' / name).read_text())
            self.assertEqual(pack.read_bytes(), (instance / '.minecraft/shaderpacks' / pack.name).read_bytes())


if __name__ == '__main__':
    unittest.main()
