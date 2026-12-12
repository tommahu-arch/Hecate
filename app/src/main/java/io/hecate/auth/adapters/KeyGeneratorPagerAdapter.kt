package io.hecate.auth.adapters

import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import io.hecate.auth.activities.fragments.PassphraseGeneratorFragment
import io.hecate.auth.activities.fragments.PasswordGeneratorFragment
import io.hecate.auth.activities.fragments.KeyGeneratorFragment

class KeyGeneratorPagerAdapter(fragment: Fragment)
    : FragmentStateAdapter(fragment) {

    private val passwordGeneratorFragment = PasswordGeneratorFragment()
    private val passphraseGeneratorFragment = PassphraseGeneratorFragment()

    override fun getItemCount(): Int {
        return KeyGeneratorFragment.KeyGeneratorTab.values().size
    }

    override fun createFragment(position: Int): Fragment {
        return when (KeyGeneratorFragment.KeyGeneratorTab.getKeyGeneratorTabByPosition(position)) {
            KeyGeneratorFragment.KeyGeneratorTab.PASSWORD -> passwordGeneratorFragment
            KeyGeneratorFragment.KeyGeneratorTab.PASSPHRASE -> passphraseGeneratorFragment
        }
    }
}