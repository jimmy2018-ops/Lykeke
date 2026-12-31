package com.lykeke.launcher.music;

import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.music.source.ThirdPartyMusicSource;

/**
 * 第三方音乐源 URL 输入段：接管 {@code page_music_sources.xml} 底部的输入框。
 *
 * <p><b>为什么单独一个类</b>：{@link MusicSourcesPageView} 纯代码行已贴近 500 上限，
 * 这里只做「回填已存 URL + 保存落盘」，不 new 任何控件、不另造样式。
 *
 * <p><b>保存时机</b>：输入法「完成」（actionDone）时落盘并给人话反馈；
 * 输入框失焦时静默落盘（点别处不丢输入）。只在本页保存 URL，不在 UI 线程发网络请求。
 */
final class MusicSourcesThirdPartyForm {

    private MusicSourcesThirdPartyForm() {
    }

    static void attach(LinearLayout pageRoot, final KeyValueStore store) {
        final EditText input = pageRoot.findViewById(R.id.et_music_sources_third_party_url);
        if (input == null || store == null) {
            return;
        }
        final String saved = ThirdPartyMusicSource.getUrl(store);
        input.setText(saved);
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(android.widget.TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    save(input, store, true);
                }
                return false;
            }
        });
        input.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus) {
                    save(input, store, false);
                }
            }
        });
    }

    private static void save(EditText input, KeyValueStore store, boolean notify) {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            store.put(ThirdPartyMusicSource.CONFIG_URL_KEY, "");
            return;
        }
        boolean ok = ThirdPartyMusicSource.saveUrl(store, text);
        if (notify || !ok) {
            int res = ok ? R.string.music_sources_third_party_saved
                    : R.string.music_sources_status_invalid_url;
            Toast.makeText(input.getContext(), res, Toast.LENGTH_SHORT).show();
        }
    }
}
