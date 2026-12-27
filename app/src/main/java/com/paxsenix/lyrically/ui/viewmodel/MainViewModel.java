package com.paxsenix.lyrically.ui.viewmodel;

import android.app.Application;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.paxsenix.lyrically.data.repository.MusicRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainViewModel extends AndroidViewModel {

	private static final String TAG = "MainViewModel";

	private final MusicRepository repository = new MusicRepository();
	private final ExecutorService executor = Executors.newSingleThreadExecutor();

	private final MutableLiveData<ArrayList<HashMap<String, Object>>> songs = new MutableLiveData<>();
	private final MutableLiveData<Boolean> loading = new MutableLiveData<>(false);

	public MainViewModel(@NonNull Application application) {
		super(application);
	}

	public LiveData<ArrayList<HashMap<String, Object>>> getSongs() {
		return songs;
	}

	public LiveData<Boolean> getLoading() {
		return loading;
	}

	public void loadMusic(final String sortType, final boolean ascending) {
		loading.setValue(true);
		executor.execute(() -> {
			try {
				ArrayList<HashMap<String, Object>> result = repository.loadSongs(getApplication(), sortType, ascending);
				songs.postValue(result != null ? result : new ArrayList<>());
			} catch (Exception e) {
				Log.e(TAG, "Failed to load local songs", e);
				songs.postValue(new ArrayList<>());
			} finally {
				loading.postValue(false);
			}
		});
	}

	@Override
	protected void onCleared() {
		super.onCleared();
		executor.shutdownNow();
	}
}
