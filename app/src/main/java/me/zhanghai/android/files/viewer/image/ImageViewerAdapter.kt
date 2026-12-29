/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.viewer.image

import android.graphics.BitmapFactory
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load
import coil.size.Size
import com.davemorrissey.labs.subscaleview.ImageSource
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView.DefaultOnImageEventListener
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.coil.fadeIn
import me.zhanghai.android.files.databinding.ImageViewerItemBinding
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asMimeType
import me.zhanghai.android.files.file.asMimeTypeOrNull
import me.zhanghai.android.files.file.contentError
import me.zhanghai.android.files.file.errorText
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.log.Logger
import me.zhanghai.android.files.log.toLogString
import me.zhanghai.android.files.provider.common.AndroidFileTypeDetector
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.ui.compose.LOAD_SPINNER_MIN_SHOWN_MILLIS
import me.zhanghai.android.files.ui.view.SimpleAdapter
import me.zhanghai.android.files.util.fadeInUnsafe
import me.zhanghai.android.files.util.fadeOut
import me.zhanghai.android.files.util.fadeOutUnsafe
import me.zhanghai.android.files.util.layoutInflater
import me.zhanghai.android.files.util.shortAnimTime
import kotlin.math.max

private val log = Logger("ImageViewer")

class ImageViewerAdapter(
    private val lifecycleOwner: LifecycleOwner,
    private val listener: (View) -> Unit
) : SimpleAdapter<Path, ImageViewerAdapter.ViewHolder>() {
    override val hasStableIds: Boolean
        get() = true

    override fun getItemId(position: Int): Long = getItem(position).hashCode().toLong()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(ImageViewerItemBinding.inflate(parent.context.layoutInflater, parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val path = getItem(position)
        val binding = holder.binding
        // The image views only get the tap once there is an image: the rest is for loading and error.
        binding.root.setOnClickListener(listener)
        // Not OnPhotoTapListener, which ignores the space around the photo.
        binding.image.setOnViewTapListener { view, _, _ -> listener(view) }
        binding.largeImage.setOnClickListener(listener)
        loadImage(holder, path)
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)

        holder.job?.cancel()
        val binding = holder.binding
        binding.image.dispose()
        binding.largeImage.recycle()
    }

    private fun loadImage(holder: ViewHolder, path: Path) {
        val binding = holder.binding
        binding.progress.fadeInUnsafe(true)
        binding.errorView.fadeOutUnsafe(gone = true)
        binding.image.isVisible = false
        binding.largeImage.isVisible = false
        holder.minErrorUptimeMillis = 0
        holder.job?.cancel()
        holder.job = lifecycleOwner.lifecycleScope.launch { loadImageOrShowError(holder, path) }
    }

    private fun retryLoadImage(holder: ViewHolder, path: Path) {
        // Tapped again while the button is fading out.
        if (holder.job?.isActive == true) {
            return
        }
        val binding = holder.binding
        holder.job = lifecycleOwner.lifecycleScope.launch {
            // Both are in the center, so one after another.
            binding.errorView.fadeOut(gone = true)
            binding.progress.fadeInUnsafe(true)
            holder.minErrorUptimeMillis =
                SystemClock.uptimeMillis() + LOAD_SPINNER_MIN_SHOWN_MILLIS
            loadImageOrShowError(holder, path)
        }
    }

    private suspend fun loadImageOrShowError(holder: ViewHolder, path: Path) {
        val imageInfo = try {
            withContext(Dispatchers.IO) { path.loadImageInfo() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            showError(holder, path, e)
            return
        }
        loadImageWithInfo(holder, path, imageInfo)
    }

    private fun Path.loadImageInfo(): ImageInfo {
        val attributes = readAttributes(BasicFileAttributes::class.java)
        val mimeType = AndroidFileTypeDetector.getMimeType(this, attributes).asMimeType()
        val bitmapOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        newInputStream().use { BitmapFactory.decodeStream(it, null, bitmapOptions) }
        return ImageInfo(
            attributes, bitmapOptions.outWidth, bitmapOptions.outHeight,
            bitmapOptions.outMimeType?.asMimeTypeOrNull() ?: mimeType
        )
    }

    private fun loadImageWithInfo(holder: ViewHolder, path: Path, imageInfo: ImageInfo) {
        val binding = holder.binding
        if (!imageInfo.shouldUseLargeImageView) {
            binding.image.apply {
                isVisible = true
                load(path to imageInfo.attributes) {
                    size(Size.ORIGINAL)
                    fadeIn(context.shortAnimTime)
                    listener(
                        onSuccess = { _, _ -> binding.progress.fadeOutUnsafe() },
                        onError = { _, result -> onDecodeError(holder, path, result.throwable) }
                    )
                }
            }
        } else {
            binding.largeImage.apply {
                setDoubleTapZoomDuration(300)
                orientation = SubsamplingScaleImageView.ORIENTATION_USE_EXIF
                // Otherwise OnImageEventListener.onReady() is never called.
                isVisible = true
                alpha = 0f
                setOnImageEventListener(object : DefaultOnImageEventListener() {
                    override fun onReady() {
                        setDoubleTapZoomScale(binding.largeImage.cropScale)
                        binding.progress.fadeOutUnsafe()
                        binding.largeImage.fadeInUnsafe(true)
                    }

                    override fun onImageLoadError(e: Exception) {
                        onDecodeError(holder, path, e)
                    }
                })
                setImageRestoringSavedState(ImageSource.uri(path.fileProviderUri))
            }
        }
    }

    private val ImageInfo.shouldUseLargeImageView: Boolean
        get() {
            // See BitmapFactory.cpp encodedFormatToString()
            if (mimeType == MimeType.IMAGE_GIF) {
                return false
            }
            if (width <= 0 || height <= 0) {
                return false
            }
            // 4 bytes per pixel for ARGB_8888.
            if (width * height * 4 > MAX_BITMAP_SIZE) {
                return true
            }
            if (width > 2048 || height > 2048) {
                val ratio = width.toFloat() / height
                if (ratio < 0.5 || ratio > 2) {
                    return true
                }
            }
            return false
        }

    private val SubsamplingScaleImageView.cropScale: Float
        get() {
            val viewWidth = (width - paddingLeft - paddingRight)
            val viewHeight = (height - paddingTop - paddingBottom)
            val orientation = appliedOrientation
            val rotated90Or270 = orientation == SubsamplingScaleImageView.ORIENTATION_90
                || orientation == SubsamplingScaleImageView.ORIENTATION_270
            val imageWidth = if (rotated90Or270) sHeight else sWidth
            val imageHeight = if (rotated90Or270) sWidth else sHeight
            return max(viewWidth.toFloat() / imageWidth, viewHeight.toFloat() / imageHeight)
        }

    private fun onDecodeError(holder: ViewHolder, path: Path, throwable: Throwable) {
        holder.job = lifecycleOwner.lifecycleScope.launch { showError(holder, path, throwable) }
    }

    private suspend fun showError(holder: ViewHolder, path: Path, throwable: Throwable) {
        val error = contentError(path, throwable)
        log.w(error) { "Картинка ${path.toLogString()} не загружена" }
        // The same error may come back at once, and the progress would only flash.
        delay(holder.minErrorUptimeMillis - SystemClock.uptimeMillis())
        val binding = holder.binding
        val text = error.errorText(binding.root.context)
        val onRetry = if (canRetryImage(error)) {
            { retryLoadImage(holder, path) }
        } else {
            null
        }
        binding.image.isVisible = false
        binding.largeImage.isVisible = false
        binding.errorView.setContent { ImageError(text, onRetry) }
        // Both are in the center, so one after another.
        binding.progress.fadeOut()
        binding.errorView.fadeInUnsafe(true)
    }

    companion object {
        // @see android.graphics.RecordingCanvas#MAX_BITMAP_SIZE
        private const val MAX_BITMAP_SIZE = 100 * 1024 * 1024
    }

    class ViewHolder(val binding: ImageViewerItemBinding) : RecyclerView.ViewHolder(binding.root) {
        // Loading, or finding out why it failed: must not touch the view once it shows another image.
        var job: Job? = null

        // When an error may be shown: not at once after a retry.
        var minErrorUptimeMillis = 0L
    }

    private class ImageInfo(
        val attributes: BasicFileAttributes,
        val width: Int,
        val height: Int,
        val mimeType: MimeType
    )
}
