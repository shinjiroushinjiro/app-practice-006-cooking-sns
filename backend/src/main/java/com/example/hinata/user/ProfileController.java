package com.example.hinata.user;

import com.example.hinata.user.ProfileMapper.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 会員の番号・名前・一言を返す窓口（ほかの人のページに使う）。直す窓口は、MeController の自分の分だけ。 */
@RestController
public class ProfileController {

	private final ProfileMapper profiles;

	ProfileController(ProfileMapper profiles) {
		this.profiles = profiles;
	}

	@GetMapping("/api/users/{id}")
	Profile user(@PathVariable long id) {
		Profile profile = this.profiles.find(id);
		if (profile == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		return profile;
	}

}
