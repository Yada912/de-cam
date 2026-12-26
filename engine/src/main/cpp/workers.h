#pragma once
#include <algorithm>
#include <thread>
#include <vector>

// Splits [0, count) into bands and runs them side by side. Budget phones have two fast cores and
// six slow ones, so more than four bands only waits for the slow ones.
template <typename F>
void inBands(int count, F work) {
    const int n = std::clamp(static_cast<int>(std::thread::hardware_concurrency()), 1, 4);
    if (n == 1 || count < 64) return work(0, count);
    std::vector<std::thread> threads;
    for (int i = 1; i < n; ++i) {
        const int a = static_cast<int>(static_cast<int64_t>(count) * i / n);
        const int b = static_cast<int>(static_cast<int64_t>(count) * (i + 1) / n);
        threads.emplace_back([=] { work(a, b); });
    }
    work(0, count / n);
    for (auto& t : threads) t.join();
}
