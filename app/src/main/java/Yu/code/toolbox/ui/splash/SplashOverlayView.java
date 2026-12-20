package Yu.code.toolbox.ui.splash;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import android.view.animation.LinearInterpolator;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import Yu.code.toolbox.R;

/**
 * 开屏 A 版「落位 SNAP」。
 *
 * 叠在 main_root 上，先画字标入场，再从首页顶部用 clipOutPath 挖出圆洞，
 * 让下面的真实首页透出来。整段动画由一个 ValueAnimator 驱动，1.78s 后移除。
 */
public class SplashOverlayView extends View {

    private static final long DURATION_MS = 1780L;
    private static final long PORTAL_START_MS = 1220L;
    private static final long PORTAL_DURATION_MS = 560L;
    private static final long BENCH_START_MS = 50L;
    private static final long BENCH_DURATION_MS = 460L;
    private static final long LETTER_START_MS = 150L;
    private static final long LETTER_STAGGER_MS = 30L;
    private static final long LETTER_DURATION_MS = 360L;
    private static final long RULE_START_MS = 500L;
    private static final long RULE_DURATION_MS = 280L;
    private static final long TAG_START_MS = 680L;
    private static final long TAG_DURATION_MS = 260L;
    private static final long GLOW_START_MS = 40L;
    private static final long GLOW_DURATION_MS = 900L;

    private static final String WORDMARK = "ToolBox";
    private static final float WORDMARK_RATIO = 52f / 300f;
    private static final float WORDMARK_MAX_DP = 72f;
    private static final float WORDMARK_TRACKING_EM = -0.055f;
    private static final float WORDMARK_RISE_DP = 26f;

    private final Paint backgroundPaint = new Paint();
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint benchPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wordPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rulePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tagPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgeGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path holePath = new Path();
    private final RectF ruleRect = new RectF();

    private final float[] letterX = new float[WORDMARK.length()];
    private final float[] letterWidth = new float[WORDMARK.length()];

    private ValueAnimator animator;
    private float elapsedMs;
    private boolean started;
    private boolean finished;

    private int backgroundColor;
    private int accentColor;
    private int mutedColor;
    private int lineColor;

    private float centerX;
    private float portalY;
    private float glowCenterY;
    private float glowRadius;
    private float benchWidth;
    private float benchY;
    private float ruleWidth;
    private float ruleY;
    private float tagBaseline;
    private float finalRadius;
    private float radiusAt32;
    private float wordBaseline;
    private float wordSize;

    public SplashOverlayView(Context context) {
        super(context);
        init(context);
    }

    public SplashOverlayView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public SplashOverlayView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        setWillNotDraw(false);
        setClickable(true);
        setFocusable(true);
        setContentDescription(context.getString(R.string.splash_accessibility));

        backgroundColor = ContextCompat.getColor(context, R.color.app_bg);
        int inkColor = ContextCompat.getColor(context, R.color.app_text_primary);
        accentColor = ContextCompat.getColor(context, R.color.app_primary);
        mutedColor = ContextCompat.getColor(context, R.color.app_text_tertiary);

        boolean night = (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        lineColor = ColorUtils.setAlphaComponent(inkColor, night ? 82 : 72);

        backgroundPaint.setColor(backgroundColor);
        backgroundPaint.setStyle(Paint.Style.FILL);

        wordPaint.setColor(inkColor);
        wordPaint.setStyle(Paint.Style.FILL);
        wordPaint.setAntiAlias(true);
        wordPaint.setSubpixelText(true);
        Typeface wordTypeface = Typeface.create("sans-serif-black", Typeface.NORMAL);
        wordPaint.setTypeface(wordTypeface);

        benchPaint.setStyle(Paint.Style.FILL);
        benchPaint.setAntiAlias(true);

        rulePaint.setColor(accentColor);
        rulePaint.setStyle(Paint.Style.FILL);
        rulePaint.setAntiAlias(true);

        tagPaint.setColor(mutedColor);
        tagPaint.setAntiAlias(true);
        tagPaint.setSubpixelText(true);
        tagPaint.setLetterSpacing(0.13f);
        tagPaint.setTextAlign(Paint.Align.CENTER);
        tagPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));

        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setColor(accentColor);
        edgePaint.setAntiAlias(true);

        edgeGlowPaint.setStyle(Paint.Style.STROKE);
        edgeGlowPaint.setColor(accentColor);
        edgeGlowPaint.setAntiAlias(true);

        setOnClickListener(v -> dismiss());
    }

    /**
     * 只有还没播过、也没被移除的开屏层才允许挂到页面上。
     * 一旦 {@link #detach()} 执行过就永久失效：它已画不出任何内容，
     * 再挂回去只会变成一层看不见的触摸拦截。
     */
    public boolean canAttach() {
        return !finished;
    }

    /**
     * 在视图 attach 后调用；只有真正冷启动时 MainActivity 会调用。
     */
    public void start() {
        if (started || finished) {
            // 已播放过/已移除：直接忽略，避免二次触发把开屏层提前摘掉或重播
            return;
        }
        started = true;
        if (!ValueAnimator.areAnimatorsEnabled()) {
            detach();
            return;
        }
        animator = ValueAnimator.ofFloat(0f, DURATION_MS);
        animator.setDuration(DURATION_MS);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(animation -> {
            elapsedMs = (float) animation.getAnimatedValue();
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (!finished) {
                    detach();
                }
            }
        });
        animator.start();
    }

    /**
     * 点按跳过：120ms 淡出后移除，不等待圆洞走完。
     */
    public void dismiss() {
        if (finished) {
            return;
        }
        finished = true;
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        // 淡出只是视觉，移除不能只依赖动画结束回调：退后台/窗口失活时
        // ViewPropertyAnimator 的结束回调可能不执行，透明遮罩会残留并吞掉点击。
        postDelayed(this::detach, 130L);
        animate().alpha(0f).setDuration(120L).withEndAction(this::detach).start();
    }

    /**
     * 立即结束并移除（不等待淡出）；退后台/窗口失活时由宿主调用。
     */
    public void finishNow() {
        if (animator != null) {
            animator.removeAllListeners();
            animator.cancel();
            animator = null;
        }
        animate().cancel();
        detach();
    }

    private void detach() {
        // 移除即永久失效：动画结束后 elapsedMs 已到终点，圆洞把整页挖空，
        // 再挂回页面上就等于盖了一层全透明但可点击的遮罩，页面会完全点不动。
        finished = true;
        setClickable(false);
        setFocusable(false);
        ViewParent parent = getParent();
        if (parent instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) parent).removeView(this);
        }
    }

    /**
     * 兜底：已经失效的开屏层如果被误挂载，立即摘掉，避免它吞掉所有点击。
     */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (finished) {
            post(this::detach);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        finished = true;
        setClickable(false);
        setFocusable(false);
        if (animator != null) {
            animator.removeAllListeners();
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    public boolean performClick() {
        super.performClick();
        dismiss();
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                return true;
            case MotionEvent.ACTION_UP:
                performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) {
            return;
        }
        float width = w;
        centerX = width * 0.5f;
        portalY = h * 0.12f;
        glowCenterY = h * 0.46f;
        glowRadius = width * 0.516f;
        finalRadius = (float) Math.hypot(width * 0.5f, h * 0.88f) + dp(2);
        radiusAt32 = width * 178f / 300f;

        wordSize = Math.min(width * WORDMARK_RATIO, dp(WORDMARK_MAX_DP));
        wordSize = Math.max(wordSize, dp(40f));
        wordPaint.setTextSize(wordSize);
        Paint.FontMetrics wordFm = wordPaint.getFontMetrics();
        wordBaseline = glowCenterY - (wordFm.ascent + wordFm.descent) * 0.5f;

        float tracking = WORDMARK_TRACKING_EM * wordSize;
        float totalWidth = 0f;
        for (int i = 0; i < WORDMARK.length(); i++) {
            letterWidth[i] = wordPaint.measureText(WORDMARK, i, i + 1);
            totalWidth += letterWidth[i];
        }
        totalWidth += tracking * (WORDMARK.length() - 1);
        float cursor = centerX - totalWidth * 0.5f;
        for (int i = 0; i < WORDMARK.length(); i++) {
            letterX[i] = cursor;
            cursor += letterWidth[i] + tracking;
        }

        benchWidth = Math.min(width * 218f / 300f, dp(280f));
        benchY = wordBaseline + wordFm.descent + dp(8);
        LinearGradient benchGradient = new LinearGradient(
                centerX - benchWidth * 0.5f, 0f,
                centerX + benchWidth * 0.5f, 0f,
                new int[]{Color.TRANSPARENT, lineColor, lineColor, Color.TRANSPARENT},
                new float[]{0f, 0.14f, 0.86f, 1f},
                Shader.TileMode.CLAMP);
        benchPaint.setShader(benchGradient);

        ruleWidth = Math.min(width * 56f / 300f, dp(72f));
        ruleY = benchY + dp(17f);

        tagPaint.setTextSize(Math.min(sp(13f), width * 0.06f));
        Paint.FontMetrics tagFm = tagPaint.getFontMetrics();
        tagBaseline = ruleY + dp(2f) + dp(16f) - tagFm.ascent;

        glowPaint.setShader(new RadialGradient(
                centerX,
                glowCenterY,
                glowRadius,
                new int[]{ColorUtils.setAlphaComponent(accentColor, 51), Color.TRANSPARENT},
                new float[]{0f, 1f},
                Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() <= 0 || getHeight() <= 0) {
            return;
        }

        float portal = clamp01((elapsedMs - PORTAL_START_MS) / PORTAL_DURATION_MS);
        float radius = portalRadius(portal);

        int save = canvas.save();
        if (radius > 0.5f) {
            holePath.reset();
            holePath.addCircle(centerX, portalY, radius, Path.Direction.CW);
            canvas.clipOutPath(holePath);
        }

        canvas.drawColor(backgroundColor);
        drawGlow(canvas);
        drawBench(canvas);
        drawWordmark(canvas);
        drawRule(canvas);
        drawTagline(canvas);

        canvas.restoreToCount(save);
        if (radius > 0.5f) {
            drawPortalEdge(canvas, radius, portal);
        }
    }

    private void drawGlow(Canvas canvas) {
        float p = clamp01((elapsedMs - GLOW_START_MS) / GLOW_DURATION_MS);
        if (p <= 0f) {
            return;
        }
        float eased = easeOutCubic(p);
        float scale = 0.72f + 0.28f * eased;
        glowPaint.setAlpha((int) (255f * eased));
        int save = canvas.save();
        canvas.translate(centerX, glowCenterY);
        canvas.scale(scale, scale);
        canvas.translate(-centerX, -glowCenterY);
        canvas.drawCircle(centerX, glowCenterY, glowRadius, glowPaint);
        canvas.restoreToCount(save);
    }

    private void drawBench(Canvas canvas) {
        float p = clamp01((elapsedMs - BENCH_START_MS) / BENCH_DURATION_MS);
        if (p <= 0f) {
            return;
        }
        float eased = easeOutCubic(p);
        int save = canvas.save();
        canvas.translate(centerX, 0f);
        canvas.scale(eased, 1f);
        canvas.translate(-centerX, 0f);
        canvas.drawRect(centerX - benchWidth * 0.5f, benchY,
                centerX + benchWidth * 0.5f, benchY + dp(1f), benchPaint);
        canvas.restoreToCount(save);
    }

    private void drawWordmark(Canvas canvas) {
        for (int i = 0; i < WORDMARK.length(); i++) {
            float p = clamp01((elapsedMs - (LETTER_START_MS + i * LETTER_STAGGER_MS))
                    / LETTER_DURATION_MS);
            if (p <= 0f) {
                continue;
            }
            float eased = easeOutBack(p);
            float y = wordBaseline + (1f - eased) * dp(WORDMARK_RISE_DP);
            float scale = 0.92f + 0.08f * eased;
            int alpha = (int) (255f * clamp01(p / 0.58f));
            wordPaint.setAlpha(alpha);

            float cx = letterX[i] + letterWidth[i] * 0.5f;
            int save = canvas.save();
            canvas.translate(cx, y);
            canvas.scale(scale, scale);
            canvas.drawText(WORDMARK, i, i + 1, -letterWidth[i] * 0.5f, 0f, wordPaint);
            canvas.restoreToCount(save);
        }
        wordPaint.setAlpha(255);
    }

    private void drawRule(Canvas canvas) {
        float p = clamp01((elapsedMs - RULE_START_MS) / RULE_DURATION_MS);
        if (p <= 0f) {
            return;
        }
        float width = ruleWidth * easeOutCubic(p);
        float half = width * 0.5f;
        ruleRect.set(centerX - half, ruleY, centerX + half, ruleY + dp(2f));
        canvas.drawRoundRect(ruleRect, dp(2f), dp(2f), rulePaint);
    }

    private void drawTagline(Canvas canvas) {
        float p = clamp01((elapsedMs - TAG_START_MS) / TAG_DURATION_MS);
        if (p <= 0f) {
            return;
        }
        float eased = easeOutCubic(p);
        tagPaint.setAlpha((int) (255f * eased));
        canvas.drawText(getContext().getString(R.string.splash_tagline),
                centerX, tagBaseline + (1f - eased) * dp(4f), tagPaint);
        tagPaint.setAlpha(255);
    }

    private void drawPortalEdge(Canvas canvas, float radius, float portal) {
        float alpha = portalEdgeAlpha(portal);
        if (alpha <= 0f) {
            return;
        }
        edgeGlowPaint.setStrokeWidth(dp(6f));
        edgeGlowPaint.setAlpha((int) (alpha * 0.18f * 255f));
        canvas.drawCircle(centerX, portalY, radius, edgeGlowPaint);

        edgePaint.setStrokeWidth(dp(1f));
        edgePaint.setAlpha((int) (alpha * 255f));
        canvas.drawCircle(centerX, portalY, radius, edgePaint);
    }

    private float portalRadius(float portal) {
        if (portal <= 0f) {
            return 0f;
        }
        if (portal < 0.32f) {
            return radiusAt32 * easeInOutCubic(portal / 0.32f);
        }
        float p = (portal - 0.32f) / 0.68f;
        return radiusAt32 + (finalRadius - radiusAt32) * easeInOutCubic(p);
    }

    private float portalEdgeAlpha(float p) {
        if (p <= 0f || p >= 1f) {
            return 0f;
        }
        if (p < 0.18f) {
            return 0.55f * (p / 0.18f);
        }
        if (p < 0.32f) {
            return 0.55f - 0.05f * ((p - 0.18f) / 0.14f);
        }
        if (p < 0.70f) {
            return 0.50f - 0.15f * ((p - 0.32f) / 0.38f);
        }
        return 0.35f * (1f - (p - 0.70f) / 0.30f);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    private float sp(float value) {
        return value * getResources().getDisplayMetrics().scaledDensity;
    }

    private static float clamp01(float value) {
        if (value < 0f) {
            return 0f;
        }
        return Math.min(value, 1f);
    }

    private static float easeOutCubic(float t) {
        float u = 1f - t;
        return 1f - u * u * u;
    }

    private static float easeInOutCubic(float t) {
        if (t < 0.5f) {
            return 4f * t * t * t;
        }
        float u = -2f * t + 2f;
        return 1f - u * u * u / 2f;
    }

    private static float easeOutBack(float t) {
        float c1 = 1.70158f;
        float c3 = c1 + 1f;
        float u = t - 1f;
        return 1f + c3 * u * u * u + c1 * u * u;
    }
}
