package com.yjbrly.llamaai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.AsyncTask;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.view.View;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

public class MainActivity extends Activity {

    private FrameLayout contentFrame;
    private TextView btnTabStart, btnTabChat;
    private View fragmentStart, fragmentChat;
    private TextView tvLog;
    private WebView webViewChat;
    private Button btnStartServer;

    private Process llamaProcess;
    private BufferedWriter processInputWriter;
    private BufferedReader processOutputReader;

    private volatile boolean isRunning = false;
    private volatile boolean serverReady = false;
    private volatile boolean webViewLoaded = false;
    private int serverPort = -1;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

    private static final String WORK_DIR_NAME = "llama";
    private static final String MODEL_NAME = "MiniCPM5-1B-Q4_K_M.gguf";  //替换成你自己的模型
    private static final String PREF_NAME = "app_pref";
    private static final String KEY_AGREED = "agreed";
    private static final String AGREEMENT_FILE = "agreement.txt";
    
    //下载llama.cpp安卓版本，放进assets！！！

    private static final String[] ASSETS_TO_COPY = {
		"llama",
		"llama-batched-bench",
		"llama-bench",
		"llama-cli",
		"llama-completion",
		"llama-debug-template-parser",
		"llama-fit-params",
		"llama-gemma3-cli",
		"llama-gguf-split",
		"llama-imatrix",
		"llama-llava-cli",
		"llama-minicpmv-cli",
		"llama-mtmd-cli",
		"llama-mtmd-debug",
		"llama-perplexity",
		"llama-quantize",
		"llama-qwen2vl-cli",
		"llama-results",
		"llama-server",
		"llama-template-analysis",
		"llama-tokenize",
		"llama-tts",
		"ggml-rpc-server",
		"libggml.so",
		"libggml-base.so",
		"libggml-cpu-android_armv8.0_1.so",
		"libggml-cpu-android_armv8.2_1.so",
		"libggml-cpu-android_armv8.2_2.so",
		"libggml-cpu-android_armv8.6_1.so",
		"libggml-cpu-android_armv9.0_1.so",
		"libggml-cpu-android_armv9.2_1.so",
		"libggml-cpu-android_armv9.2_2.so",
		"libggml-rpc.so",
		"libllama.so",
		"libllama-batched-bench-impl.so",
		"libllama-bench-impl.so",
		"libllama-cli-impl.so",
		"libllama-common.so",
		"libllama-completion-impl.so",
		"libllama-fit-params-impl.so",
		"libllama-perplexity-impl.so",
		"libllama-quantize-impl.so",
		"libllama-server-impl.so",
		"libmtmd.so",
		MODEL_NAME
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 将llama.cpp的协议，还有模型的协议放进agreement.txt
        if (!checkAgreementFileExists()) {
            Toast.makeText(this, "协议文件缺失，应用无法启动", Toast.LENGTH_LONG).show();
            finish(); // 直接退出
            return;
        }

        SharedPreferences prefs = getSharedPreferences(PREF_NAME, MODE_PRIVATE);
        boolean agreed = prefs.getBoolean(KEY_AGREED, false);
        if (!agreed) {
            // 未同意，显示协议弹窗（并传递后续初始化逻辑）
            showAgreementDialog();
            return;
        }

        // 已同意，正常初始化
        setContentView(R.layout.activity_main);
        initUI();
    }

    // 检查 assets 中是否存在 agreement.txt
    private boolean checkAgreementFileExists() {
        InputStream is = null;
        try {
            is = getAssets().open(AGREEMENT_FILE);
            return true;
        } catch (IOException e) {
            return false;
        } finally {
            if (is != null) {
                try { is.close(); } catch (IOException e) {}
            }
        }
    }

    private void showAgreementDialog() {
        // 读取协议
        String agreementText = loadAgreementText();

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("用户协议");
        builder.setMessage(agreementText);
        builder.setCancelable(false);

        builder.setPositiveButton("同意", new android.content.DialogInterface.OnClickListener() {
				@Override
				public void onClick(android.content.DialogInterface dialog, int which) {
					SharedPreferences prefs = getSharedPreferences(PREF_NAME, MODE_PRIVATE);
					prefs.edit().putBoolean(KEY_AGREED, true).apply();
					// 同意后，设置布局并初始化 UI
					setContentView(R.layout.activity_main);
					initUI();
				}
			});

        builder.setNegativeButton("不同意", new android.content.DialogInterface.OnClickListener() {
				@Override
				public void onClick(android.content.DialogInterface dialog, int which) {
					finish();
				}
			});

        AlertDialog dialog = builder.create();
        dialog.setCanceledOnTouchOutside(false);
        dialog.show();
    }

    // 从 assets 读取 agreement.txt
    private String loadAgreementText() {
        InputStream is = null;
        BufferedReader reader = null;
        try {
            is = getAssets().open(AGREEMENT_FILE);
            reader = new BufferedReader(new InputStreamReader(is));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append("\n");
            }
            return sb.toString();
        } catch (IOException e) {
            // 理论上不会发生，因为之前已检查存在
            return "协议文件读取失败，请重新安装应用。";
        } finally {
            if (reader != null) {
                try { reader.close(); } catch (IOException e) {}
            }
            if (is != null) {
                try { is.close(); } catch (IOException e) {}
            }
        }
    }

    // 初始化
    private void initUI() {
        contentFrame = (FrameLayout) findViewById(R.id.content_frame);
        btnTabStart = (TextView) findViewById(R.id.btn_tab_start);
        btnTabChat = (TextView) findViewById(R.id.btn_tab_chat);

        fragmentStart = getLayoutInflater().inflate(R.layout.fragment_start, null);
        fragmentChat = getLayoutInflater().inflate(R.layout.fragment_chat, null);

        tvLog = (TextView) fragmentStart.findViewById(R.id.tv_log);
        tvLog.setMovementMethod(new ScrollingMovementMethod());
        btnStartServer = (Button) fragmentStart.findViewById(R.id.btn_start_server);

        webViewChat = (WebView) fragmentChat.findViewById(R.id.webview_chat);
        initWebView();

        contentFrame.addView(fragmentStart);
        btnTabStart.setSelected(true);

        btnTabStart.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					switchTab(0);
				}
			});

        btnTabChat.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					switchTab(1);
				}
			});

        btnStartServer.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View v) {
					if (isRunning) {
						Toast.makeText(MainActivity.this, "服务器已在运行", Toast.LENGTH_SHORT).show();
						return;
					}
					btnStartServer.setEnabled(false);
					btnStartServer.setText("启动中...");
					new InitTask().execute();
				}
			});

        updateTabStyle();
    }
    private void initWebView() {
        WebSettings settings = webViewChat.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        webViewChat.setWebViewClient(new WebViewClient() {
				@Override
				public void onPageFinished(WebView view, String url) {
					appendLog("WebView 加载完成: " + url);
				}
			});
        webViewChat.setWebChromeClient(new WebChromeClient());
    }

    private void switchTab(int tab) {
        contentFrame.removeAllViews();
        if (tab == 0) {
            contentFrame.addView(fragmentStart);
            btnTabStart.setSelected(true);
            btnTabChat.setSelected(false);
        } else {
            contentFrame.addView(fragmentChat);
            btnTabStart.setSelected(false);
            btnTabChat.setSelected(true);
            if (serverReady && !webViewLoaded) {
                loadWebView();
            } else if (!serverReady) {
                Toast.makeText(this, "请先启动服务器", Toast.LENGTH_SHORT).show();
            }
        }
        updateTabStyle();
    }

    private void updateTabStyle() {
        if (btnTabStart.isSelected()) {
            btnTabStart.setTextColor(0xFFFFFFFF);
            btnTabStart.setTypeface(null, Typeface.BOLD);
        } else {
            btnTabStart.setTextColor(0xFF1C1C1E);
            btnTabStart.setTypeface(null, Typeface.NORMAL);
        }
        if (btnTabChat.isSelected()) {
            btnTabChat.setTextColor(0xFFFFFFFF);
            btnTabChat.setTypeface(null, Typeface.BOLD);
        } else {
            btnTabChat.setTextColor(0xFF1C1C1E);
            btnTabChat.setTypeface(null, Typeface.NORMAL);
        }
    }

    private class InitTask extends AsyncTask<Void, Void, String> {

        @Override
        protected String doInBackground(Void... params) {
            try {
                File workDir = new File(getFilesDir(), WORK_DIR_NAME);
                appendLog("工作目录: " + workDir.getAbsolutePath());
                if (!workDir.exists() && !workDir.mkdirs()) {
                    return "无法创建工作目录";
                }

                for (String fileName : ASSETS_TO_COPY) {
                    File destFile = new File(workDir, fileName);
                    if (destFile.exists()) {
                        appendLog("跳过已存在: " + fileName);
                        continue;
                    }
                    InputStream in = null;
                    FileOutputStream out = null;
                    try {
                        in = getAssets().open(fileName);
                        out = new FileOutputStream(destFile);
                        byte[] buffer = new byte[4096];
                        int len;
                        while ((len = in.read(buffer)) != -1) {
                            out.write(buffer, 0, len);
                        }
                        appendLog("复制: " + fileName);
                    } catch (IOException e) {
                        appendLog("assets 中缺失: " + fileName + "，跳过");
                    } finally {
                        if (in != null) {
                            try { in.close(); } catch (IOException e) {}
                        }
                        if (out != null) {
                            try { out.close(); } catch (IOException e) {}
                        }
                    }
                }

                File[] files = workDir.listFiles();
                if (files != null) {
                    for (File f : files) {
                        f.setReadable(true, false);
                        f.setWritable(true, false);
                        String name = f.getName();
                        if (name.startsWith("llama-") || name.endsWith(".so") || name.equals("llama")) {
                            try {
                                Runtime.getRuntime().exec(new String[]{"chmod", "755", f.getAbsolutePath()}).waitFor();
                            } catch (Exception e) {
                                appendLog("chmod 失败: " + name + " - " + e.getMessage());
                            }
                            appendLog("可执行: " + name);
                        }
                    }
                }

                Random random = new Random();
                serverPort = 10000 + random.nextInt(55536);
                appendLog("分配端口: " + serverPort);

                startLlamaServer(workDir);
                return "成功";
            } catch (Exception e) {
                return "失败: " + e.getMessage();
            }
        }

        @Override
        protected void onPostExecute(String result) {
            appendLog("初始化" + result);
            if (result.startsWith("成功")) {
                isRunning = true;
                Toast.makeText(MainActivity.this, "llama-server 正在启动...", Toast.LENGTH_SHORT).show();
                new Thread(new Runnable() {
						@Override
						public void run() {
							readOutput();
						}
					}).start();
            } else {
                Toast.makeText(MainActivity.this, result, Toast.LENGTH_LONG).show();
                btnStartServer.setEnabled(true);
                btnStartServer.setText("启动服务器");
            }
        }
    }

    private void startLlamaServer(File workDir) throws IOException {
        String modelPath = new File(workDir, MODEL_NAME).getAbsolutePath();
        String serverPath = new File(workDir, "llama-server").getAbsolutePath();

        File serverFile = new File(serverPath);
        if (!serverFile.exists()) {
            throw new IOException("llama-server 不存在: " + serverPath);
        }
        try {
            Process chmodProc = Runtime.getRuntime().exec(new String[]{"chmod", "755", serverPath});
            chmodProc.waitFor();
            appendLog("chmod 755: llama-server (exit=" + chmodProc.exitValue() + ")");
        } catch (Exception e) {
            appendLog("chmod 警告: " + e.getMessage());
        }

        StringBuilder cmd = new StringBuilder();
        cmd.append(serverPath)
			.append(" -m ").append(modelPath)
			.append(" --port ").append(serverPort)
			.append(" --temp 0.7")
			.append(" -t 6")
			.append(" --threads-batch 3")
			.append(" --mmap")
			.append(" -c 8192");
        String cmdStr = cmd.toString();

        ProcessBuilder pb = new ProcessBuilder("sh", "-c", cmdStr);
        pb.directory(workDir);
        Map<String, String> env = pb.environment();
        env.put("LD_LIBRARY_PATH", workDir.getAbsolutePath());
        pb.redirectErrorStream(true);

        appendLog("启动命令(sh): " + cmdStr);
        llamaProcess = pb.start();
        processInputWriter = new BufferedWriter(new OutputStreamWriter(llamaProcess.getOutputStream()));
        processOutputReader = new BufferedReader(new InputStreamReader(llamaProcess.getInputStream()));
    }

    private void readOutput() {
        try {
            String line;
            while (isRunning && (line = processOutputReader.readLine()) != null) {
                final String out = line;
                uiHandler.post(new Runnable() {
						@Override
						public void run() {
							appendLog(out);
							if (!serverReady && out.contains("listening on")) {
								serverReady = true;
								appendLog("服务器已启动，端口 " + serverPort);
								btnStartServer.setEnabled(false);
								btnStartServer.setText("已启动");
								switchTab(1);
							}
						}
					});
            }
        } catch (IOException e) {
            appendLog("读取异常: " + e.getMessage());
        } finally {
            isRunning = false;
            appendLog("进程已结束");
            uiHandler.post(new Runnable() {
					@Override
					public void run() {
						btnStartServer.setEnabled(true);
						btnStartServer.setText("启动服务器");
					}
				});
        }
    }

    private void loadWebView() {
        if (webViewLoaded) return;
        String url = "http://127.0.0.1:" + serverPort;
        appendLog("加载 WebView: " + url);
        webViewChat.loadUrl(url);
        webViewLoaded = true;
    }

    private void appendLog(final String msg) {
        uiHandler.post(new Runnable() {
				@Override
				public void run() {
					if (tvLog != null) {
						tvLog.append("[" + dateFormat.format(new Date()) + "] " + msg + "\n");
						int scrollAmount = tvLog.getLayout() != null ?
                            tvLog.getLayout().getLineTop(tvLog.getLineCount()) - tvLog.getHeight() : 0;
						if (scrollAmount > 0) tvLog.scrollTo(0, scrollAmount);
					}
				}
			});
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        isRunning = false;
        if (llamaProcess != null) {
            llamaProcess.destroy();
        }
        if (processInputWriter != null) {
            try { processInputWriter.close(); } catch (IOException ignored) {}
        }
        if (processOutputReader != null) {
            try { processOutputReader.close(); } catch (IOException ignored) {}
        }
        if (webViewChat != null) {
            webViewChat.destroy();
        }
    }
}
