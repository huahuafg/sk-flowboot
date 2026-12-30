package com.sk.boot.auth.service;

import cn.hutool.captcha.AbstractCaptcha;
import cn.hutool.captcha.CaptchaUtil;
import cn.hutool.captcha.generator.CodeGenerator;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.sk.boot.common.constant.RedisConstants;
import com.sk.boot.auth.enums.CaptchaTypeEnum;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.config.property.CaptchaProperties;
import com.sk.boot.auth.exception.CaptchaException;
import com.sk.boot.auth.model.resp.CaptchaInfo;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.QuadCurve2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * 验证码服务
 *
 * @author Ray.Hao
 * @since 3.1.0
 */
@Service
@RequiredArgsConstructor
public class CaptchaService {

    private static final Color CAPTCHA_BG = new Color(247, 248, 252);
    private static final Color MATH_OPERATOR_COLOR = new Color(217, 72, 15);
    private static final Color CHAR_COLOR = new Color(59, 63, 156);
    private static final Color CURVE_COLOR = new Color(59, 63, 156, 20);
    private static final Color NOISE_DOT_COLOR = new Color(59, 63, 156, 18);

    private final RedisTemplate<String, Object> redisTemplate;
    private final CaptchaProperties captchaProperties;
    private final CodeGenerator codeGenerator;
    private final Font captchaFont;

    /**
     * 生成验证码
     */
    public CaptchaInfo generate() {
        String captchaType = captchaProperties.getType();
        int width = captchaProperties.getWidth();
        int height = captchaProperties.getHeight();
        int interfereCount = captchaProperties.getInterfereCount();
        int codeLength = captchaProperties.getCode().getLength();

        String captchaCode;
        String imageBase64Data;
        if (CaptchaTypeEnum.GIF.name().equalsIgnoreCase(captchaType)) {
            AbstractCaptcha captcha = CaptchaUtil.createGifCaptcha(width, height, codeLength);
            captcha.setGenerator(codeGenerator);
            captcha.setTextAlpha(captchaProperties.getTextAlpha());
            captcha.setFont(captchaFont);
            captchaCode = captcha.getCode();
            imageBase64Data = captcha.getImageBase64Data();
        } else if (CaptchaTypeEnum.CIRCLE.name().equalsIgnoreCase(captchaType)
                || CaptchaTypeEnum.LINE.name().equalsIgnoreCase(captchaType)
                || CaptchaTypeEnum.SHEAR.name().equalsIgnoreCase(captchaType)) {
            captchaCode = codeGenerator.generate();
            imageBase64Data = renderCleanCaptchaBase64(captchaCode, width, height, interfereCount);
        } else {
            throw new IllegalArgumentException("Invalid captcha type: " + captchaType);
        }

        String captchaId = IdUtil.fastSimpleUUID();
        redisTemplate.opsForValue().set(
                StrUtil.format(RedisConstants.Captcha.IMAGE_CODE, captchaId),
                captchaCode,
                captchaProperties.getExpireSeconds(),
                TimeUnit.SECONDS
        );

        return CaptchaInfo.builder()
                .captchaId(captchaId)
                .captchaBase64(imageBase64Data)
                .build();
    }

    /**
     * 2 倍超采样重绘清晰克制的验证码 PNG（不修改传入的 Redis 原始校验码）
     */
    private String renderCleanCaptchaBase64(String rawCode, int width, int height, int interfereCount) {
        final int scale = 2;
        final int canvasW = Math.max(width, 1) * scale;
        final int canvasH = Math.max(height, 1) * scale;

        BufferedImage image = new BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);

            // 统一浅灰底色，与前端验证码容器背景融合
            g.setColor(CAPTCHA_BG);
            g.fillRect(0, 0, canvasW, canvasH);

            ThreadLocalRandom random = ThreadLocalRandom.current();

            // 极淡同色系细弧线干扰（仅靛蓝低透明度，避免引入第三色）
            int curveCount = Math.max(1, Math.min(interfereCount, 3));
            g.setStroke(new BasicStroke(1.2f * scale, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(CURVE_COLOR);
            for (int i = 0; i < curveCount; i++) {
                double x1 = random.nextDouble(0, canvasW * 0.25);
                double y1 = random.nextDouble(canvasH * 0.15, canvasH * 0.85);
                double ctrlX = random.nextDouble(canvasW * 0.25, canvasW * 0.75);
                double ctrlY = random.nextDouble(canvasH * 0.05, canvasH * 0.95);
                double x2 = random.nextDouble(canvasW * 0.75, canvasW);
                double y2 = random.nextDouble(canvasH * 0.15, canvasH * 0.85);
                g.draw(new QuadCurve2D.Double(x1, y1, ctrlX, ctrlY, x2, y2));
            }

            // 极淡微噪点（仅靛蓝低透明度）
            g.setColor(NOISE_DOT_COLOR);
            for (int i = 0; i < 12; i++) {
                int r = (int) Math.round(random.nextDouble(1.0, 1.4) * scale);
                int x = random.nextInt(0, Math.max(1, canvasW - r));
                int y = random.nextInt(0, Math.max(1, canvasH - r));
                g.fillOval(x, y, r, r);
            }

            Font drawFont = captchaFont.deriveFont(Font.BOLD, (float) (captchaFont.getSize() * scale));
            g.setFont(drawFont);
            List<String> tokens = formatDisplayTokens(rawCode, drawFont);

            float alpha = Math.max(0.92f, Math.min(1.0f,
                    captchaProperties.getTextAlpha() == null ? 0.95f : captchaProperties.getTextAlpha()));
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));

            FontMetrics metrics = g.getFontMetrics();
            int gap = 8 * scale;
            int[] charWidths = new int[tokens.size()];
            int totalW = Math.max(0, (tokens.size() - 1) * gap);
            for (int i = 0; i < tokens.size(); i++) {
                charWidths[i] = metrics.stringWidth(tokens.get(i));
                totalW += charWidths[i];
            }

            double cursorX = (canvasW - totalW) / 2.0;
            double centerY = canvasH / 2.0;
            int baselineOffset = (metrics.getAscent() - metrics.getDescent()) / 2;

            for (int i = 0; i < tokens.size(); i++) {
                String token = tokens.get(i);
                int charW = charWidths[i];
                double centerX = cursorX + charW / 2.0;
                cursorX += charW + gap;

                AffineTransform prev = g.getTransform();
                g.setColor(isMathOperatorToken(token) ? MATH_OPERATOR_COLOR : CHAR_COLOR);
                double angle = Math.toRadians(random.nextDouble(-12.0, 12.0));
                double offsetY = random.nextDouble(-1.5, 1.5) * scale;
                g.translate(centerX, centerY + offsetY);
                g.rotate(angle);
                g.drawString(token, (float) (-charW / 2.0), (float) baselineOffset);
                g.setTransform(prev);
            }
        } finally {
            g.dispose();
        }

        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", baos);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(baos.toByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to render captcha image", e);
        }
    }

    private List<String> formatDisplayTokens(String rawCode, Font drawFont) {
        String text = rawCode == null ? "" : rawCode.trim();
        boolean isMathExpr = text.endsWith("=");
        boolean canDisplayMultiply = drawFont.canDisplay('×');
        List<String> tokens = new ArrayList<>(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isWhitespace(ch)) {
                continue;
            }
            if (isMathExpr && ch == '=') {
                continue;
            }
            if (isMathExpr && ch == '*' && canDisplayMultiply) {
                tokens.add("×");
            } else {
                tokens.add(String.valueOf(ch));
            }
        }
        return tokens;
    }

    private boolean isMathOperatorToken(String token) {
        return "+".equals(token)
                || "-".equals(token)
                || "*".equals(token)
                || "×".equals(token)
                || "/".equals(token);
    }

    /**
     * 校验验证码，失败抛异常
     *
     * @param captchaId   验证码ID
     * @param captchaCode 用户输入的验证码
     * @throws CaptchaException 验证码错误或过期
     */
    public void validate(String captchaId, String captchaCode) {
        if (StrUtil.isBlank(captchaId) || StrUtil.isBlank(captchaCode)) {
            throw new CaptchaException(ResultCode.USER_VERIFICATION_CODE_ERROR);
        }

        String cacheKey = StrUtil.format(RedisConstants.Captcha.IMAGE_CODE, captchaId);
        String cachedCode = (String) redisTemplate.opsForValue().get(cacheKey);
        if (cachedCode == null) {
            throw new CaptchaException(ResultCode.USER_VERIFICATION_CODE_EXPIRED);
        }

        if (!codeGenerator.verify(cachedCode, captchaCode)) {
            throw new CaptchaException(ResultCode.USER_VERIFICATION_CODE_ERROR);
        }

        redisTemplate.delete(cacheKey);
    }

}
