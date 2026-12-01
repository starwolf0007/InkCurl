package ca.mpreg.webgpuviewer.filter

import androidx.webgpu.BufferUsage
import androidx.webgpu.GPUBindGroupEntry
import androidx.webgpu.GPUBuffer
import androidx.webgpu.GPUBufferDescriptor
import androidx.webgpu.GPUTextureView
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Clean-room chroma-protected, luminance-space soft-knee page whitening filter.
 *
 * Designed from the InkCurl GPU Pipeline Audit:
 * - Off by default (`active == false`), so [FilterChain] bypasses it with zero VRAM/GPU cost.
 * - Gentle preset (`b = 0.04, w = 0.95, k = 0.10, gamma = 1.10`): cleans yellowed paper while
 *   protecting 10% manga screentones, pastel skies, and comic skin tones via chroma gating.
 * - B&W Scan preset (`b = 0.08, w = 0.90, k = 0.06, gamma = 1.25`): stronger cleanup strictly
 *   for faded monochrome manga scans.
 * - Runs display-only (never before InkMap/Trim/Bubble detection).
 */
class FilterPageWhitening : FilterFullscreen() {

    enum class Mode {
        OFF,
        GENTLE,
        BW_SCAN,
    }

    @Volatile
    var mode: Mode = Mode.OFF
        set(value) {
            if (field == value) return
            field = value
            paramsDirty = true
            invalidate()
        }

    /** Optional per-page estimated paper RGB (from bright low-saturation pixels), clamped safely. */
    @Volatile
    var paperRgb: FloatArray = floatArrayOf(1f, 1f, 1f)
        set(value) {
            if (value.size == 3) {
                field = value.copyOf()
                paramsDirty = true
                if (active) invalidate()
            }
        }

    @Volatile
    private var paramsDirty = true

    override val active: Boolean
        get() = mode != Mode.OFF

    override val label: String = "FilterPageWhitening"

    private var uniformBuffer: GPUBuffer? = null

    private val uniformBytes: ByteBuffer by lazy {
        ByteBuffer.allocateDirect(UNIFORM_SIZE_BYTES).order(ByteOrder.nativeOrder())
    }

    private fun ensureUniformBuffer(): GPUBuffer {
        uniformBuffer?.let { return it }
        val buf = device.createBuffer(
            GPUBufferDescriptor(
                label = "FilterPageWhitening.uniforms",
                size = UNIFORM_SIZE_BYTES.toLong(),
                usage = BufferUsage.Uniform or BufferUsage.CopyDst,
            ),
        )
        uniformBuffer = buf
        paramsDirty = true
        return buf
    }

    override fun prepare(srcWidth: Int, srcHeight: Int) {
        val buf = ensureUniformBuffer()
        if (!paramsDirty) return
        paramsDirty = false

        val (blackPoint, whitePoint, shoulderK, gamma, chromaGate) = when (mode) {
            Mode.GENTLE -> Preset(0.04f, 0.95f, 0.10f, 1.10f, 1.0f)
            Mode.BW_SCAN -> Preset(0.08f, 0.90f, 0.06f, 1.25f, 0.0f)
            Mode.OFF -> Preset(0.0f, 1.0f, 0.10f, 1.0f, 1.0f)
        }

        // Cap per-channel paper white-balance gain at 1.25x so blue skies never warm-shift.
        val gainR = (1f / paperRgb[0].coerceAtLeast(0.80f)).coerceIn(1.0f, 1.25f)
        val gainG = (1f / paperRgb[1].coerceAtLeast(0.80f)).coerceIn(1.0f, 1.25f)
        val gainB = (1f / paperRgb[2].coerceAtLeast(0.80f)).coerceIn(1.0f, 1.25f)

        val bytes = uniformBytes
        bytes.clear()
        bytes.putFloat(blackPoint)
        bytes.putFloat(whitePoint)
        bytes.putFloat(shoulderK)
        bytes.putFloat(gamma)
        bytes.putFloat(gainR)
        bytes.putFloat(gainG)
        bytes.putFloat(gainB)
        bytes.putFloat(chromaGate)
        bytes.flip()
        device.queue.writeBuffer(buf, 0, bytes)
    }

    override fun entries(src: GPUTextureView): Array<GPUBindGroupEntry> = arrayOf(
        GPUBindGroupEntry(binding = 0, buffer = ensureUniformBuffer()),
        GPUBindGroupEntry(binding = 1, textureView = src),
    )

    override fun cleanup() {
        super.cleanup()
        uniformBuffer?.close()
        uniformBuffer = null
        paramsDirty = true
    }

    override val code: String = """
        struct WhitenParams {
            black_point: f32,
            white_point: f32,
            shoulder_k: f32,
            gamma: f32,
            gain_r: f32,
            gain_g: f32,
            gain_b: f32,
            chroma_gate: f32,
        };

        @group(0) @binding(0) var<uniform> params: WhitenParams;
        @group(0) @binding(1) var src_tex: texture_2d<f32>;

        @fragment
        fn fs_main(in: VertexOutput) -> @location(0) vec4<f32> {
            let sample = textureLoad(src_tex, vec2<i32>(in.pos.xy), 0);
            var rgb = sample.rgb;

            // Compute HSV saturation for chroma-gated white balance.
            let cmax = max(rgb.r, max(rgb.g, rgb.b));
            let cmin = min(rgb.r, min(rgb.g, rgb.b));
            let sat = select(0.0, (cmax - cmin) / cmax, cmax > 1e-5);

            let wb_weight = select(1.0, 1.0 - smoothstep(0.12, 0.35, sat), params.chroma_gate > 0.5);
            let gain = mix(vec3<f32>(1.0), vec3<f32>(params.gain_r, params.gain_g, params.gain_b), wb_weight);
            rgb = min(rgb * gain, vec3<f32>(1.0));

            // BT.709 luminance levels stretch with C1 rational soft-shoulder knee.
            let luma = dot(rgb, vec3<f32>(0.2126, 0.7152, 0.0722));
            let span = max(params.white_point - params.black_point, 1e-4);
            let t = max(0.0, (luma - params.black_point) / span);
            let s0 = 1.0 - params.shoulder_k;
            let y_knee = select(
                s0 + params.shoulder_k * ((t - s0) / ((t - s0) + params.shoulder_k)),
                t,
                t <= s0,
            );
            let y_out = clamp(pow(clamp(y_knee, 0.0, 1.0), params.gamma), 0.0, 1.0);
            let scale = y_out / max(luma, 1e-5);
            let final_rgb = clamp(rgb * scale, vec3<f32>(0.0), vec3<f32>(1.0));
            return vec4<f32>(final_rgb, sample.a);
        }
    """.trimIndent()

    private data class Preset(
        val blackPoint: Float,
        val whitePoint: Float,
        val shoulderK: Float,
        val gamma: Float,
        val chromaGate: Float,
    )

    private companion object {
        const val UNIFORM_SIZE_BYTES = 32
    }
}
