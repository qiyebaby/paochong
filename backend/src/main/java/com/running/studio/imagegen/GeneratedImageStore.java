package com.running.studio.imagegen;

import com.running.studio.common.ApiException;
import com.running.studio.config.StudioProperties;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import org.springframework.stereotype.Service;

/**
 * 生成图片落盘：后端数据目录 generated-images/ 下，统一转 JPEG，
 * 经 GET /api/generated-images/{name} 访问（登录后），image_url 存该相对路径。
 */
@Service
public class GeneratedImageStore {
    public static final String URL_PREFIX = "/api/generated-images/";
    private final Path directory;

    public GeneratedImageStore(StudioProperties properties) {
        this.directory = properties.dataDirectory().resolve("generated-images");
    }

    /** 保存整图，返回可访问 URL。 */
    public String save(byte[] imageBytes) {
        return writeJpeg(decode(imageBytes));
    }

    /** 四宫格：左上/右上/左下/右下四等分，每格居中裁 16:9 后分别保存，返回 4 个 URL。 */
    public List<String> saveQuadrants(byte[] imageBytes) {
        BufferedImage image = decode(imageBytes);
        int halfW = image.getWidth() / 2, halfH = image.getHeight() / 2;
        if (halfW < 64 || halfH < 64) throw new ApiException(502, "生成图片太小，无法四等分裁剪");
        List<String> urls = new ArrayList<>(4);
        int[][] origins = {{0, 0}, {halfW, 0}, {0, halfH}, {halfW, halfH}};
        for (int[] origin : origins) {
            BufferedImage quadrant = image.getSubimage(origin[0], origin[1],
                Math.min(halfW, image.getWidth() - origin[0]),
                Math.min(halfH, image.getHeight() - origin[1]));
            urls.add(writeJpeg(crop16x9(quadrant)));
        }
        return urls;
    }

    /** 读取已保存图片；文件名只认本服务生成的 UUID.jpg，防目录穿越。 */
    public byte[] read(String name) {
        if (name == null || !name.matches("[0-9a-fA-F-]{36}\\.jpg"))
            throw new ApiException(404, "图片不存在");
        try {
            Path file = directory.resolve(name);
            if (!Files.isRegularFile(file)) throw new ApiException(404, "图片不存在");
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new ApiException(404, "图片不存在");
        }
    }

    static BufferedImage crop16x9(BufferedImage image) {
        int w = image.getWidth(), h = image.getHeight();
        int cropW = w, cropH = w * 9 / 16;
        if (cropH > h) { cropH = h; cropW = h * 16 / 9; }
        return image.getSubimage((w - cropW) / 2, (h - cropH) / 2, cropW, cropH);
    }

    private BufferedImage decode(byte[] bytes) {
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null) throw new ApiException(502, "生成结果不是可识别的图片");
            return image;
        } catch (IOException e) {
            throw new ApiException(502, "生成结果不是可识别的图片");
        }
    }

    private String writeJpeg(BufferedImage image) {
        BufferedImage rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = rgb.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        graphics.drawImage(image, 0, 0, java.awt.Color.WHITE, null);
        graphics.dispose();
        String name = UUID.randomUUID() + ".jpg";
        try {
            Files.createDirectories(directory);
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
            try (ImageOutputStream output = ImageIO.createImageOutputStream(buffer)) {
                writer.setOutput(output);
                ImageWriteParam param = writer.getDefaultWriteParam();
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(0.85f);
                writer.write(null, new IIOImage(rgb, null, null), param);
            } finally { writer.dispose(); }
            Files.write(directory.resolve(name), buffer.toByteArray());
        } catch (IOException e) {
            throw new ApiException(500, "生成图片保存失败，请检查后端数据目录是否可写");
        }
        return URL_PREFIX + name;
    }
}
